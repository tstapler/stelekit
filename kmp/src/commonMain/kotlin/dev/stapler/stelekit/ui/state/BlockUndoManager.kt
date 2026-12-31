package dev.stapler.stelekit.ui.state

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Manages undo/redo history for block editing operations.
 *
 * Capped at [maxHistory] entries (oldest discarded on overflow). Redo stack is
 * cleared whenever a new operation is recorded, matching standard editor behaviour.
 */
class BlockUndoManager(private val scope: CoroutineScope, private val maxHistory: Int = 100) {

    internal class Steps(val undo: suspend () -> Unit, val redo: (suspend () -> Unit)?)

    /**
     * An operation's place in the history, taken when it starts. Its steps are known only once the database has it, and by
     * then later edits may have been recorded. Undo waits for them; an operation that came to nothing gives its place up.
     */
    inner class Place internal constructor() {
        private val steps = CompletableDeferred<Steps?>()

        fun record(undo: suspend () -> Unit, redo: (suspend () -> Unit)? = null) {
            steps.complete(Steps(undo, redo))
        }

        /** True when the operation was recorded; otherwise its place is given up. */
        fun close(): Boolean {
            if (!steps.complete(null)) return true
            history.update { it.copy(undo = it.undo - this) }
            publish()
            return false
        }

        internal suspend fun await(): Steps? = steps.await()
    }

    // One immutable value, swapped whole: typing records from the UI thread, structural edits from a background one.
    private data class History(val undo: List<Place> = emptyList(), val redo: List<Place> = emptyList(), val recorded: Long = 0)

    private val history = MutableStateFlow(History())

    /** Held while choosing the next step, so that two quick undos keep their order when the first has to wait. */
    private val choosing = Mutex()

    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

    fun reserve(): Place {
        val place = Place()
        history.update { History((it.undo + place).takeLast(maxHistory), recorded = it.recorded + 1) }
        publish()
        return place
    }

    fun record(undo: suspend () -> Unit, redo: (suspend () -> Unit)? = null) {
        reserve().record(undo, redo)
    }

    fun undo(): Job = scope.launch {
        var recorded = 0L
        val (place, steps) = choosing.withLock {
            next { it.undo.lastOrNull()?.to(it.copy(undo = it.undo.dropLast(1))) }.also { recorded = history.value.recorded }
        } ?: return@launch
        steps.undo()
        // An entry that cannot be redone also cuts off the ones undone before it, and so does an edit made meanwhile.
        history.update { it.copy(redo = if (steps.redo != null && it.recorded == recorded) it.redo + place else emptyList()) }
        publish()
    }

    fun redo(): Job = scope.launch {
        val (place, steps) = choosing.withLock {
            next { it.redo.lastOrNull()?.to(it.copy(redo = it.redo.dropLast(1))) }
        } ?: return@launch
        steps.redo?.invoke() ?: return@launch
        history.update { it.copy(undo = it.undo + place) }
        publish()
    }

    /** Takes entries off the history until one has steps, waiting for one whose operation is still under way. */
    private suspend fun next(pick: (History) -> Pair<Place, History>?): Pair<Place, Steps>? {
        while (true) {
            val current = history.value
            val (place, rest) = pick(current) ?: return null
            if (history.compareAndSet(current, rest)) place.await()?.let { return place to it }
        }
    }

    private fun publish() {
        val now = history.value
        _canUndo.value = now.undo.isNotEmpty()
        _canRedo.value = now.redo.isNotEmpty()
    }
}

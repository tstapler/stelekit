package dev.stapler.stelekit.ui.state

import dev.stapler.stelekit.table.TableParseResult
import dev.stapler.stelekit.table.TableParser
import dev.stapler.stelekit.db.BlockUpdateEvent
import dev.stapler.stelekit.db.DatabaseWriteActor
import dev.stapler.stelekit.db.GraphLoader
import dev.stapler.stelekit.db.GraphWriter
import dev.stapler.stelekit.logging.Logger
import dev.stapler.stelekit.model.Block
import dev.stapler.stelekit.model.BlockUuid
import dev.stapler.stelekit.model.PageUuid
import dev.stapler.stelekit.outliner.BlockSorter
import dev.stapler.stelekit.performance.DebounceManager
import dev.stapler.stelekit.repository.BlockRepository
import dev.stapler.stelekit.repository.wouldCreateCycle
import dev.stapler.stelekit.repository.DirectRepositoryWrite
import dev.stapler.stelekit.repository.PageRepository
import dev.stapler.stelekit.ui.screens.FormatAction
import dev.stapler.stelekit.util.FractionalIndexing
import dev.stapler.stelekit.domain.RawBlock
import dev.stapler.stelekit.util.UuidGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import arrow.core.right
import dev.stapler.stelekit.clipboard.BlockClipboard
import dev.stapler.stelekit.clipboard.BlockTreeAlgorithms
import dev.stapler.stelekit.clipboard.ClipboardOperation
import dev.stapler.stelekit.model.EffectiveNotesPath

private const val MAX_OUTSTANDING_CONTENTS = 16
private const val OUTSTANDING_MAX_AGE = 64
private const val MAX_TRACKED_BLOCKS = 8

internal const val NO_SIBLING_TO_MOVE_PAST = "No sibling to move past"

/**
 * Single source of truth for block state across all screens (JournalsView, PageView).
 *
 * Uses a dirty-set pattern for optimistic updates:
 * - Local edits update state immediately and mark blocks as "dirty"
 * - Reactive DB emissions merge with local state: dirty blocks keep their local content
 * - When the DB confirms a write (version matches), the dirty flag clears
 *
 * This eliminates the race condition where reactive re-emissions overwrite local edits.
 *
 * User-edit writes are routed through [DatabaseWriteActor] when one is injected, so they
 * queue behind any in-progress Phase-3 bulk load without contending for the raw SQLite write
 * lock. The [DirectRepositoryWrite] opt-in remains for the fallback path (tests, in-memory
 * backend) and for structural operations that still call the repository directly.
 * Each direct-repository call site carries a function-level @OptIn(DirectRepositoryWrite::class)
 * so the bypass is explicit and visible at the narrowest possible scope.
 */
class BlockStateManager(
    private val blockRepository: BlockRepository,
    private val graphLoader: GraphLoader,
    // Default scope owns its own lifecycle so callers stored in remember{} don't pass
    // rememberCoroutineScope(), which is cancelled when the composable leaves composition.
    // Tests inject a TestCoroutineScope for deterministic scheduling.
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val graphWriter: GraphWriter? = null,
    private val pageRepository: PageRepository? = null,
    private val graphPathProvider: () -> EffectiveNotesPath? = { null },
    private val writeActor: DatabaseWriteActor? = null,
    private val histogramWriter: dev.stapler.stelekit.performance.HistogramWriter? = null,
    // When provided, observePage uses initial-pull + invalidation-driven re-query instead of a
    // standing SQLDelight subscription. Each emission is a set of page UUIDs that were written;
    // WILDCARD_PAGE_UUID means all observed pages should re-query.
    private val invalidationSource: SharedFlow<Set<PageUuid>>? = null,
    // Push path: typed events from the actor for in-app hot-path edits.
    // BlocksWritten: full list (structural ops — delete, merge).
    // Patch variants: single-field updates applied directly to _blocks with zero DB re-query.
    private val pushSource: SharedFlow<BlockUpdateEvent>? = null,
) : BlockEditingPort, BlockStructurePort, BlockSelectionPort, BlockNavigationPort {
    private val logger = Logger("BlockStateManager")
    private val diskWriteDebounce = DebounceManager(scope, 300L)

    // When a DatabaseWriteActor is injected, user-edit writes go through it so they
    // are serialized behind any in-progress Phase-3 bulk load without holding a raw
    // SQLite write lock. Falls back to direct repository calls (tests, in-memory backend).
    // Each helper carries @OptIn(DirectRepositoryWrite::class) at the narrowest scope so the
    // bypass is explicit and visible; the class no longer carries a blanket opt-in.
    @OptIn(DirectRepositoryWrite::class)
    private suspend fun writeBlock(block: Block) =
        writeActor?.saveBlock(block) ?: blockRepository.saveBlock(block)

    @OptIn(DirectRepositoryWrite::class)
    private suspend fun writeContentOnly(blockUuid: BlockUuid, content: String, pageUuid: PageUuid) =
        writeActor?.updateBlockContentOnly(blockUuid, content, pageUuid)
            ?: blockRepository.updateBlockContentOnly(blockUuid, content)

    @OptIn(DirectRepositoryWrite::class)
    private suspend fun writePropertiesOnly(blockUuid: BlockUuid, properties: Map<String, String>, pageUuid: PageUuid) =
        writeActor?.updateBlockPropertiesOnly(blockUuid, properties, pageUuid)
            ?: blockRepository.updateBlockPropertiesOnly(blockUuid, properties)

    @OptIn(DirectRepositoryWrite::class)
    private suspend fun writeSplitBlock(
        blockUuid: BlockUuid,
        cursorPosition: Int,
        newBlockUuid: BlockUuid?,
    ) = writeActor?.splitBlock(blockUuid, cursorPosition, newBlockUuid)
        ?: blockRepository.splitBlock(blockUuid, cursorPosition, newBlockUuid)

    @OptIn(DirectRepositoryWrite::class)
    private suspend fun writeMergeBlocks(
        blockUuid: BlockUuid,
        nextBlockUuid: BlockUuid,
        separator: String,
        pageUuid: PageUuid,
    ) = writeActor?.mergeBlocks(blockUuid, nextBlockUuid, separator, pageUuid)
        ?: blockRepository.mergeBlocks(blockUuid, nextBlockUuid, separator)

    @OptIn(DirectRepositoryWrite::class)
    private suspend fun writeDeleteBlockStructural(blockUuid: BlockUuid, pageUuid: PageUuid) =
        writeActor?.deleteBlockStructural(blockUuid, pageUuid)
            ?: blockRepository.deleteBlock(blockUuid)

    @OptIn(DirectRepositoryWrite::class)
    private suspend fun writeDeleteBulk(uuids: List<String>, deleteChildren: Boolean) =
        writeActor?.execute { blockRepository.deleteBulk(uuids.map { BlockUuid(it) }, deleteChildren) }
            ?: blockRepository.deleteBulk(uuids.map { BlockUuid(it) }, deleteChildren)

    @OptIn(DirectRepositoryWrite::class)
    private suspend fun writeMoveBlock(uuid: BlockUuid, newParentUuid: BlockUuid?, position: String) =
        writeActor?.execute { blockRepository.moveBlock(uuid, newParentUuid, position) }
            ?: blockRepository.moveBlock(uuid, newParentUuid, position)

    @OptIn(DirectRepositoryWrite::class)
    private suspend fun writeIndentBlock(uuid: BlockUuid) =
        writeActor?.execute { blockRepository.indentBlock(uuid) }
            ?: blockRepository.indentBlock(uuid)

    @OptIn(DirectRepositoryWrite::class)
    private suspend fun writeOutdentBlock(uuid: BlockUuid) =
        writeActor?.execute { blockRepository.outdentBlock(uuid) }
            ?: blockRepository.outdentBlock(uuid)

    @OptIn(DirectRepositoryWrite::class)
    private suspend fun writeMoveBlockUp(uuid: BlockUuid) =
        writeActor?.execute { blockRepository.moveBlockUp(uuid) }
            ?: blockRepository.moveBlockUp(uuid)

    @OptIn(DirectRepositoryWrite::class)
    private suspend fun writeMoveBlockDown(uuid: BlockUuid) =
        writeActor?.execute { blockRepository.moveBlockDown(uuid) }
            ?: blockRepository.moveBlockDown(uuid)

    private val _moveNotices = MutableSharedFlow<String>(extraBufferCapacity = 1)

    /** Why a move did nothing, for the toolbar to show and announce. */
    val moveNotices: SharedFlow<String> = _moveNotices.asSharedFlow()

    private fun List<Block>.siblingsOf(blockUuid: BlockUuid): List<Block> {
        val parent = firstOrNull { it.uuid == blockUuid }?.parentUuid
        return filter { it.parentUuid == parent }.sortedBy { it.position }
    }

    // ---- Active page sessions ----

    private val _activePageUuids = MutableStateFlow<Set<String>>(emptySet())
    val activePageUuids: StateFlow<Set<String>> = _activePageUuids.asStateFlow()

    // ---- Block state (per-page) ----

    private val _blocks = MutableStateFlow<Map<String, List<Block>>>(emptyMap())
    val blocks: StateFlow<Map<String, List<Block>>> = _blocks.asStateFlow()

    /** Blocks whose content was updated locally but not yet confirmed by DB re-emission.
     *  MutableStateFlow<Map> provides thread-safe CAS updates from concurrent Default-dispatcher
     *  coroutines without requiring platform-specific atomics. */
    private val _dirtyBlocks = MutableStateFlow<Map<String, Long>>(emptyMap())

    /**
     * Number of [applyContentChange] content writes issued for a block whose [BlockUpdateEvent.BlockContentPatched]
     * confirmation hasn't arrived yet (or, on failure, hasn't been accounted for directly).
     *
     * Needed because [BlockUpdateEvent.BlockContentPatched] carries no version — the write-actor's
     * DB row has its own independent `version = version + 1` counter (see SteleDatabase.sq's
     * updateBlockContent), unrelated to the UI-local keystroke version used for [_dirtyBlocks]. If
     * [applyContentPatch] cleared dirty and applied the confirmation's content the instant *a*
     * write confirmed, a confirmation for an *older* keystroke arriving after a *newer* keystroke's
     * optimistic update landed would silently revert already-typed text — the root cause of the
     * Android "text jumps back and erases words while typing" bug. Only clear dirty once every
     * issued write has been accounted for, and never apply the confirmation's content: [_blocks]
     * already holds the correct, possibly-newer, optimistic content.
     */
    private val _pendingContentWriteCounts = MutableStateFlow<Map<String, Int>>(emptyMap())

    /**
     * Per block, the table contents this manager wrote whose confirmation has not been seen yet. A confirmation that
     * matches one is our own even when the pending count already drained (a late confirmation); a patch that matches
     * nothing outstanding is foreign. The actor emits confirmations with `tryEmit`, which can drop one, so entries also
     * expire: oldest-first beyond [MAX_OUTSTANDING_CONTENTS] contents, after [OUTSTANDING_MAX_AGE] newer writes, when a
     * foreign write is adopted, and when the page is unobserved or the block is gone.
     */
    private val outstandingWrites = MutableStateFlow<Map<String, Map<String, OutstandingWrite>>>(emptyMap())
    private val writeOrdinal = MutableStateFlow(0L)

    private class OutstandingWrite(val count: Int, val ordinal: Long)

    private fun isTableShaped(text: String) = '|' in text && TableParser.parse(text) is TableParseResult.Parsed

    private fun noteWriteIssued(uuidStr: String, oldContent: String, content: String) {
        // A new local write supersedes any foreign edit held back while the editor was open: the DB is about to hold
        // the user's text, so adopting the held edit later would desync memory from it.
        deferredForeign.update { it - uuidStr }
        if (!isTableShaped(content) && !isTableShaped(oldContent)) return
        val ordinal = writeOrdinal.updateAndGet { it + 1 }
        outstandingWrites.update { m ->
            val live = (m[uuidStr] ?: emptyMap()).filterValues { it.ordinal > ordinal - OUTSTANDING_MAX_AGE }
            val room = if (content !in live && live.size >= MAX_OUTSTANDING_CONTENTS) {
                live - live.entries.minBy { it.value.ordinal }.key
            } else {
                live
            }
            val next = room + (content to OutstandingWrite((room[content]?.count ?: 0) + 1, ordinal))
            (if (m.size > MAX_TRACKED_BLOCKS) pruneGoneBlocks(m) else m) + (uuidStr to next)
        }
    }

    private fun pruneGoneBlocks(m: Map<String, Map<String, OutstandingWrite>>): Map<String, Map<String, OutstandingWrite>> {
        val present = _blocks.value.values.flatMapTo(HashSet()) { blocks -> blocks.map { it.uuid.value } }
        return m.filterKeys { it in present }
    }

    /** Consumes one outstanding confirmation of [content] for [uuidStr]; false when none was outstanding. */
    private fun takeOutstanding(uuidStr: String, content: String): Boolean {
        var took = false
        outstandingWrites.update { m ->
            val inner = m[uuidStr]
            val n = inner?.get(content)
            took = n != null
            if (inner == null || n == null) return@update m
            val next = if (n.count <= 1) inner - content else inner + (content to OutstandingWrite(n.count - 1, n.ordinal))
            if (next.isEmpty()) m - uuidStr else m + (uuidStr to next)
        }
        return took
    }

    /** Foreign table edits that arrived while the raw editor had the block open: block -> (local content then, foreign content). */
    private val deferredForeign = MutableStateFlow<Map<String, Pair<String, String>>>(emptyMap())

    /**
     * Which blocks' text the database may not hold yet: writes issued and not returned, and when each block was last
     * edited. A read of the database is only as new as the moment it started, so [mergeBlocks] takes a copy from before
     * the read and leaves alone the text of every block edited since, or still being written then.
     */
    private data class TextEdits(
        val ordinal: Long = 0,
        val inFlight: Map<String, Int> = emptyMap(),
        val lastEdit: Map<String, Long> = emptyMap(),
        /** Lines joined onto another one, which the database may still hold, and their pages. */
        val joinedAway: Map<String, String> = emptyMap(),
    ) {
        fun aheadOf(mark: TextEdits): Set<String> =
            inFlight.keys + mark.inFlight.keys + lastEdit.filterValues { it > mark.ordinal }.keys

        fun joinedAwaySince(mark: TextEdits): Set<String> =
            if (joinedAway.isEmpty()) emptySet() else joinedAway.keys intersect aheadOf(mark)

        fun isJoining(pageUuid: String): Boolean = joinedAway.any { (line, page) -> page == pageUuid && line in inFlight }
    }

    private val textEdits = MutableStateFlow(TextEdits())

    private fun noteTextEdit(uuidStr: String) = textEdits.update {
        val next = it.ordinal + 1
        it.copy(
            ordinal = next,
            inFlight = it.inFlight + (uuidStr to (it.inFlight[uuidStr] ?: 0) + 1),
            lastEdit = it.lastEdit + (uuidStr to next),
        )
    }

    private fun noteTextWritten(uuidStr: String) = textEdits.update {
        val left = (it.inFlight[uuidStr] ?: 1) - 1
        it.copy(inFlight = if (left > 0) it.inFlight + (uuidStr to left) else it.inFlight - uuidStr)
    }

    /** Returns the remaining pending-write count for [uuidStr] after decrementing by one. */
    private fun decrementPendingContentWrite(uuidStr: String): Int {
        var remaining = 0
        _pendingContentWriteCounts.update { counts ->
            remaining = (counts[uuidStr] ?: 1) - 1
            if (remaining <= 0) counts - uuidStr else counts + (uuidStr to remaining)
        }
        return remaining
    }

    /**
     * UUIDs of pages that have at least one block with unsaved local edits.
     * Used by [dev.stapler.stelekit.db.GraphLoader] to protect only truly-dirty pages
     * from auto-reload when an external file change is detected — open-but-unedited pages
     * (e.g. the journals page being viewed) are reloaded normally so live updates appear.
     */
    val dirtyPageUuids: StateFlow<Set<String>> = combine(_dirtyBlocks, _blocks) { dirtyBlocks, blocks ->
        if (dirtyBlocks.isEmpty()) emptySet()
        else {
            val dirtyBlockSet = dirtyBlocks.keys
            blocks.entries
                .filter { (_, blockList) -> blockList.any { it.uuid.value in dirtyBlockSet } }
                .map { it.key }
                .toSet()
        }
    }.stateIn(scope, SharingStarted.Eagerly, emptySet())

    /**
     * UUIDs of blocks that were inserted optimistically into [_blocks] but whose DB write is
     * still in-flight. Prevents reactive re-emissions from dropping the block before the DB
     * confirms it (the block won't appear in incomingBlocks until the write commits).
     *
     * Type: [MutableStateFlow]<[Set]<[String]>> (not CopyOnWriteArraySet).
     *
     * Lifecycle (coroutine-sequential in [addBlockToPage]):
     *   1. UUID added before the block is put in [_blocks], so that no refresh in between can drop it
     *   2. UUID removed immediately after [blockRepository.saveBlock] returns
     * Once removed, the next [mergeBlocks] call will find the block in [incomingBlocks] and
     * treat it as confirmed.
     *
     * On DB write failure the block is rolled back from [_blocks] only if the block's content
     * is still equal to what was written (content-equality guard). If the user typed while the
     * write was in-flight the content will have changed, so the block is kept in [_blocks] and
     * the next debounced save will retry the write.
     */
    private val pendingNewBlockUuids = MutableStateFlow<Set<String>>(emptySet())

    /** UUIDs of blocks that have unsaved local edits. Used by ViewModel to protect pages from external overwrites. */
    val dirtyBlockUuids: Set<String> get() = _dirtyBlocks.value.keys

    private val observationJobs = mutableMapOf<String, Job>()
    // Delayed-cancellation jobs: unobservePage schedules cancellation after a keepalive window
    // so quick back-navigation reuses the live observation instead of cold-starting.
    private val pendingUnobserve = mutableMapOf<String, Job>()

    // ---- Editing focus ----

    private val _editingBlockUuid = MutableStateFlow<BlockUuid?>(null)
    override val editingBlockUuid: StateFlow<BlockUuid?> = _editingBlockUuid.asStateFlow()

    private val _editingCursorIndex = MutableStateFlow<Int?>(null)
    override val editingCursorIndex: StateFlow<Int?> = _editingCursorIndex.asStateFlow()

    private val _editingSelectionRange = MutableStateFlow<IntRange?>(null)
    override val editingSelectionRange: StateFlow<IntRange?> = _editingSelectionRange.asStateFlow()

    private val _collapsedBlockUuids = MutableStateFlow<Set<String>>(emptySet())
    override val collapsedBlockUuids: StateFlow<Set<String>> = _collapsedBlockUuids.asStateFlow()

    // ---- Selection state (delegated to BlockSelectionManager) ----

    private val selection = BlockSelectionManager(
        blocksSnapshot = { _blocks.value },
        visibleBlocksForPage = ::getVisibleBlocksForPage
    )
    override val selectedBlockUuids: StateFlow<Set<String>> get() = selection.selectedBlockUuids
    override val isInSelectionMode: StateFlow<Boolean> get() = selection.isInSelectionMode

    override fun enterSelectionMode(uuid: BlockUuid) = selection.enterSelectionMode(uuid.value)
    override fun toggleBlockSelection(uuid: BlockUuid) = selection.toggleBlockSelection(uuid.value)
    override fun extendSelectionByOne(up: Boolean) = selection.extendSelectionByOne(up)
    override fun extendSelectionTo(uuid: BlockUuid) = selection.extendSelectionTo(uuid.value)
    override fun selectAll(pageUuid: PageUuid) = selection.selectAll(pageUuid.value)
    override fun clearSelection() = selection.clearSelection()
    private fun subtreeDedup(uuids: Set<String>, pageUuid: String) = selection.subtreeDedup(uuids, pageUuid)

    // ---- Clipboard state ----

    private val _blockClipboard = MutableStateFlow(BlockClipboard())
    override val blockClipboard: StateFlow<BlockClipboard> = _blockClipboard.asStateFlow()

    /**
     * Delete all currently selected blocks (and their subtrees) in a single
     * undo-able operation. Clears the selection when done.
     */
    override fun deleteSelectedBlocks(): Job = scope.launch {
        val selected = selection.selectedBlockUuids.value
        if (selected.isEmpty()) return@launch
        // Determine page UUID from the first selected block
        val pageUuid = _blocks.value.entries
            .find { (_, blocks) -> blocks.any { it.uuid.value in selected } }
            ?.key ?: return@launch
        val before = takePageSnapshot(pageUuid)
        val toDelete = subtreeDedup(selected, pageUuid)
        inUndoOrder {
            writeDeleteBulk(toDelete, deleteChildren = true)
            pullBlocksForPage(PageUuid(pageUuid))
            queueDiskSave(pageUuid)
            val after = takePageSnapshot(pageUuid)
            record(
                undo = { restorePageToSnapshot(pageUuid, before) },
                redo = { restorePageToSnapshot(pageUuid, after) }
            )
        }
        clearSelection()
    }

    private fun snapshotSelectedBlocks(op: ClipboardOperation): Job = scope.launch {
        val selected = selection.selectedBlockUuids.value
        if (selected.isEmpty()) return@launch

        val pageUuid = _blocks.value.entries
            .find { (_, blocks) -> blocks.any { it.uuid.value in selected } }
            ?.key ?: return@launch

        val roots = subtreeDedup(selected, pageUuid)
        val allBlocks = _blocks.value[pageUuid] ?: emptyList()
        val byUuid = BlockTreeAlgorithms.indexByUuid(allBlocks)
        val childrenByParent = BlockTreeAlgorithms.indexChildren(allBlocks)
        val sortedRoots = BlockSorter.sort(allBlocks).filter { it.uuid.value in roots }.map { it.uuid.value }
        val blocksToClip = sortedRoots.flatMap { BlockTreeAlgorithms.collectSubtree(it, byUuid, childrenByParent) }

        _blockClipboard.value = BlockClipboard().withBlocks(blocksToClip, op, "")
    }

    /**
     * Snapshot the selected blocks and their full subtrees (visual order, subtree-deduped)
     * into [_blockClipboard] for a later [pasteBlocks] call.
     *
     * Does NOT clear the selection — the user can paste multiple times.
     */
    override fun copySelectedBlocks(): Job = snapshotSelectedBlocks(ClipboardOperation.COPY)

    /**
     * Snapshot selected blocks + subtrees into clipboard with CUT operation.
     * Blocks are NOT removed yet — removal happens when [pasteBlocks] is called.
     */
    override fun cutSelectedBlocks(): Job = snapshotSelectedBlocks(ClipboardOperation.CUT)

    /**
     * Clear the clipboard. Used on mobile to cancel a pending CUT without pasting.
     */
    override fun clearClipboard() {
        _blockClipboard.value = BlockClipboard()
    }

    /**
     * Paste the clipboard blocks AFTER [afterBlockUuid] on the same page.
     * Each pasted block gets a new UUID v7. Internal parent/child relationships
     * within the clipboard are preserved via UUID remapping.
     * Triggers queueDiskSave. When the clipboard operation is CUT, originals are
     * deleted after a successful paste and the clipboard is cleared.
     */
    override fun pasteBlocks(afterBlockUuid: BlockUuid): Job = scope.launch {
        pasteClipboardBlocks(_blockClipboard.value, afterBlockUuid, replaceBlankTarget = false)
    }

    /**
     * Pastes HTML-derived [rawBlocks] (from [dev.stapler.stelekit.domain.HtmlBlockConverter]) after
     * [afterBlockUuid] without touching the block clipboard. Level-2 items nest under the preceding
     * block; everything else becomes a sibling. A blank, childless target is replaced by the first
     * pasted block rather than left behind as an empty row.
     */
    fun pasteHtmlBlocks(afterBlockUuid: BlockUuid, rawBlocks: List<RawBlock>): Job = scope.launch {
        val target = findBlockOrNull(afterBlockUuid) ?: return@launch
        val now = kotlin.time.Clock.System.now()
        var lastTopLevel: Block? = null
        var position: String? = null
        val blocks = rawBlocks.map { raw ->
            val isNested = raw.level >= 2 && lastTopLevel != null
            val parent = if (isNested) lastTopLevel else null
            if (!isNested) position = dev.stapler.stelekit.util.FractionalIndexing.generateKeyBetween(position, null)
            Block(
                uuid = BlockUuid(UuidGenerator.generateV7()),
                pageUuid = target.pageUuid,
                parentUuid = parent?.uuid,
                content = raw.content.trim(),
                level = if (isNested) 1 else 0,
                position = if (isNested) "a0" else position!!,
                createdAt = now,
                updatedAt = now,
            ).also { if (!isNested) lastTopLevel = it }
        }
        pasteClipboardBlocks(
            BlockClipboard().withBlocks(blocks, ClipboardOperation.COPY, ""),
            afterBlockUuid,
            replaceBlankTarget = true,
        )
    }

    @OptIn(DirectRepositoryWrite::class)
    private suspend fun pasteClipboardBlocks(
        clip: BlockClipboard,
        afterBlockUuid: BlockUuid,
        replaceBlankTarget: Boolean,
    ) {
        if (clip.isEmpty) return

        val pageUuidStr = _blocks.value.entries
            .find { (_, blocks) -> blocks.any { it.uuid == afterBlockUuid } }
            ?.key ?: return

        val afterBlock = _blocks.value[pageUuidStr]?.find { it.uuid == afterBlockUuid } ?: return
        val allBlocks = _blocks.value[pageUuidStr] ?: emptyList()
        val before = takePageSnapshot(pageUuidStr)

        // 1. Build UUID remapping (old uuid string → new uuid string)
        val clipBlocks = clip.entries.map { it.block }
        val clipUuidSet = clipBlocks.map { it.uuid.value }.toSet()
        val uuidMap: Map<String, String> = clipBlocks.associate { b ->
            b.uuid.value to UuidGenerator.generateV7()
        }
        // 2. Identify root blocks
        val rootBlocks = clipBlocks.filter { b ->
            b.parentUuid == null || b.parentUuid?.value !in clipUuidSet
        }

        // 3. Compute insertion context
        val siblings = allBlocks
            .filter { it.parentUuid == afterBlock.parentUuid }
            .sortedBy { it.position }
        val existingRightSibling = siblings.firstOrNull { it.position > afterBlock.position }
        val nextSiblingPos = existingRightSibling?.position
        val insertionParentUuid = afterBlock.parentUuid
        val lastPastedRootNewUuid = uuidMap[rootBlocks.lastOrNull()?.uuid?.value]

        val now = kotlin.time.Clock.System.now()
        val pastedBlocks = BlockTreeAlgorithms.buildPastedTree(
            clipBlocks = clipBlocks,
            rootBlocks = rootBlocks,
            uuidMap = uuidMap,
            afterBlock = afterBlock,
            insertionParentUuid = insertionParentUuid?.value,
            nextSiblingPos = nextSiblingPos,
            now = now,
        )

        // BUG 4 fix: register new UUIDs as pending before write so merge doesn't drop them
        val newUuids = uuidMap.values.toSet()
        pendingNewBlockUuids.update { it + newUuids }

        // 6. Write to DB atomically (BUG 5 fix: track success; BUG 1 fix: repair right-sibling leftUuid)
        val chainRepair = if (existingRightSibling != null && lastPastedRootNewUuid != null)
            listOf(existingRightSibling.copy(leftUuid = lastPastedRootNewUuid.let { dev.stapler.stelekit.model.BlockUuid(it) }))
        else emptyList()

        inUndoOrder {
            var success = true
            writeActor?.execute {
                blockRepository.saveBlocksAtomicWithChainRepair(pastedBlocks, chainRepair)
                    .onLeft { logger.error("pasteBlocks: atomic write failed: $it"); success = false }
                Unit.right()
            } ?: run {
                blockRepository.saveBlocksAtomicWithChainRepair(pastedBlocks, chainRepair)
                    .onLeft { logger.error("pasteBlocks: atomic write failed: $it"); success = false }
            }

            // BUG 4 fix: remove pending after write completes
            pendingNewBlockUuids.update { it - newUuids }

            if (!success) return  // BUG 5 fix: early exit on DB error

            // 7. Update in-memory state and persist
            //    Onto the page as it is now: it may have been typed in while the write waited.
            _blocks.update { state ->
                val existing = (state[pageUuidStr] ?: allBlocks).filter { it.uuid.value !in newUuids }.map {
                    if (it.uuid == existingRightSibling?.uuid && lastPastedRootNewUuid != null) it.copy(leftUuid = BlockUuid(lastPastedRootNewUuid)) else it
                }
                state + (pageUuidStr to (existing + pastedBlocks))
            }
            queueDiskSave(pageUuidStr)

            val targetIsBlank = blocksForPage(pageUuidStr).let { page ->
                page.find { it.uuid == afterBlock.uuid }?.content?.isBlank() == true && page.none { it.parentUuid == afterBlock.uuid }
            }
            if (replaceBlankTarget && targetIsBlank) {
                writeDeleteBlockStructural(afterBlock.uuid, afterBlock.pageUuid)
                    .onRight {
                        _blocks.update { state ->
                            state + (pageUuidStr to state[pageUuidStr].orEmpty().filter { it.uuid != afterBlock.uuid })
                        }
                        queueDiskSave(pageUuidStr)
                    }
                    .onLeft { logger.error("pasteClipboardBlocks: could not remove blank target: $it") }
            }

            // Handle CUT: delete original blocks after successful paste
            if (clip.isCut) {
                val cutUuids = clipBlocks.map { it.uuid }
                var cutSuccess = true
                writeActor?.execute {
                    blockRepository.deleteBulk(cutUuids, deleteChildren = false)
                        .onLeft { logger.error("pasteBlocks CUT: delete originals failed: $it"); cutSuccess = false }
                    Unit.right()
                } ?: blockRepository.deleteBulk(cutUuids, deleteChildren = false)
                    .onLeft { logger.error("pasteBlocks CUT: delete originals failed (no actor): $it"); cutSuccess = false }

                if (cutSuccess) {
                    val cutUuidSet = cutUuids.map { it.value }.toSet()
                    _blocks.update { state ->
                        state.mapValues { (_, blocks) -> blocks.filter { it.uuid.value !in cutUuidSet } }
                    }
                    _blockClipboard.value = BlockClipboard()
                }
            }

            // 8. Record undo
            val after = takePageSnapshot(pageUuidStr)
            record(
                undo = { restorePageToSnapshot(pageUuidStr, before) },
                redo = { restorePageToSnapshot(pageUuidStr, after) }
            )
        }
    }

    /**
     * Move all currently selected blocks to a new parent, inserting after [insertAfterUuid].
     * Selected blocks are sorted by their current visual position, subtree-deduplicated,
     * and moved sequentially. Each call to [blockRepository.moveBlock] repairs the linked-list
     * chain incrementally, so position indices are safe to compute as (startPosition + loopIndex).
     *
     * Wraps the entire operation in a single undo entry.
     */
    override fun moveSelectedBlocks(newParentUuid: BlockUuid?, insertAfterUuid: BlockUuid?): Job = scope.launch {
        val selected = selection.selectedBlockUuids.value
        if (selected.isEmpty()) return@launch

        val pageUuid = _blocks.value.entries
            .find { (_, blocks) -> blocks.any { it.uuid.value in selected } }
            ?.key ?: return@launch

        // A target inside the moved subtree would detach it from the page: move nothing.
        val parents = _blocks.value[pageUuid].orEmpty().associate { it.uuid to it.parentUuid }
        if (selected.any { wouldCreateCycle(BlockUuid(it), newParentUuid) { uuid -> parents[uuid] } }) {
            clearSelection()
            return@launch
        }

        val before = takePageSnapshot(pageUuid)

        // Sort selected UUIDs by their current visual order
        val visible = getVisibleBlocksForPage(pageUuid)
        val sortedSelected = visible
            .filter { it.uuid.value in selected }
            .map { it.uuid.value }

        // Remove descendants of other selected blocks to avoid double-move
        val toMove = subtreeDedup(sortedSelected.toSet(), pageUuid)

        if (toMove.isEmpty()) {
            clearSelection()
            return@launch
        }

        // Compute fractional position range for insertion
        val allBlocks = _blocks.value[pageUuid] ?: emptyList()
        val siblings = allBlocks.filter { it.parentUuid == newParentUuid }.sortedBy { it.position }
        val insertAfterBlock = if (insertAfterUuid != null) allBlocks.find { it.uuid == insertAfterUuid } else null
        val afterPosition = insertAfterBlock?.position
        val nextSiblingPosition = if (insertAfterBlock != null) {
            siblings.firstOrNull { it.position > insertAfterBlock.position }?.position
        } else {
            siblings.firstOrNull()?.position
        }

        inUndoOrder {
            // Move each block in sorted order, generating sequential fractional keys
            var prevMovePosition: String? = afterPosition
            toMove.forEach { uuid ->
                val newPos = dev.stapler.stelekit.util.FractionalIndexing.generateKeyBetween(prevMovePosition, nextSiblingPosition)
                prevMovePosition = newPos
                writeMoveBlock(BlockUuid(uuid), newParentUuid, newPos)
            }

            // Refresh state
            pullBlocksForPage(PageUuid(pageUuid))
            queueDiskSave(pageUuid)

            val after = takePageSnapshot(pageUuid)
            record(
                undo = { restorePageToSnapshot(pageUuid, before) },
                redo = { restorePageToSnapshot(pageUuid, after) }
            )
        }
        clearSelection()
    }

    // ---- Formatting events (toolbar → active BlockItem) ----

    private val _formatEvents = MutableSharedFlow<FormatAction>(extraBufferCapacity = 1)
    override val formatEvents: SharedFlow<FormatAction> = _formatEvents.asSharedFlow()

    override fun requestFormat(action: FormatAction) {
        _formatEvents.tryEmit(action)
    }

    // ---- Todo-toggle events (keyboard/toolbar/palette → active BlockItem) ----
    // Mirrors formatEvents/requestFormat's exact decoupling shape (Story C.1.1), kept as its
    // own dedicated SharedFlow rather than folded into FormatAction/formatEvents — see the
    // TodoState Pattern Decision.

    private val _todoToggleEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val todoToggleEvents: SharedFlow<Unit> = _todoToggleEvents.asSharedFlow()

    fun requestTodoToggle() {
        _todoToggleEvents.tryEmit(Unit)
    }

    // ---- Undo/redo (delegated to BlockUndoManager) ----

    private val undoManager = BlockUndoManager(scope)
    val canUndo: StateFlow<Boolean> get() = undoManager.canUndo
    val canRedo: StateFlow<Boolean> get() = undoManager.canRedo

    private val _undoRecordCount = MutableStateFlow(0L)

    /** Total undo entries recorded; lets a surface detect entries it did not make itself. */
    val undoRecordCount: StateFlow<Long> = _undoRecordCount.asStateFlow()

    fun record(undo: suspend () -> Unit, redo: (suspend () -> Unit)? = null) {
        undoManager.record(undo, redo)
        _undoRecordCount.update { it + 1 }
    }

    /**
     * Runs an edit that is recorded only once the database has it, with its place in the history taken now: what is typed
     * while it waits is undone before it, not after.
     */
    private inline fun inUndoOrder(edit: BlockUndoManager.Place.() -> Unit) {
        val place = undoManager.reserve()
        try {
            place.edit()
        } finally {
            if (place.close()) _undoRecordCount.update { it + 1 }
        }
    }

    override fun undo(): Job = undoManager.undo()
    override fun redo(): Job = undoManager.redo()

    // ---- Page observation ----

    /**
     * One-shot pull: fetch the current block list for [pageUuid] from the repository and
     * merge it into [_blocks] using dirty-set semantics.
     *
     * Used as the query body inside the invalidation-driven [collectLatest] loop in [observePage].
     * Also called for initial population so the first paint is always correct.
     */
    private suspend fun pullBlocksForPage(pageUuid: PageUuid) {
        val pageUuidStr = pageUuid.value
        val mark = textEdits.value
        val result = blockRepository.getBlocksForPage(pageUuid).first()
        val incomingBlocks = result.getOrNull() ?: return
        _blocks.update { current ->
            val localBlocks = current[pageUuidStr] ?: emptyList()
            val merged = mergeBlocks(localBlocks, incomingBlocks, mark)
            current + (pageUuidStr to merged)
        }
    }

    /**
     * Start observing blocks for a page. Triggers lazy load if needed.
     * Uses dirty-set merge: incoming blocks only overwrite local state if
     * the block is NOT dirty (i.e., has no unconfirmed local edit).
     *
     * When [invalidationSource] is provided (production path), uses initial pull +
     * invalidation-driven [collectLatest] re-queries instead of a standing SQLDelight
     * subscription. Each [invalidationSource] emission is a set of page UUIDs that were
     * written; [DatabaseWriteActor.WILDCARD_PAGE_UUID] signals all pages must re-query.
     *
     * When [invalidationSource] is null (in-memory / test path), falls back to the
     * original standing subscription so existing tests continue to work.
     */
    fun observePage(pageUuid: PageUuid, isContentLoaded: Boolean = true) {
        val pageUuidStr = pageUuid.value
        _activePageUuids.update { it + pageUuidStr }
        // Cancel pending unobserve on re-navigation within the keepalive window
        pendingUnobserve.remove(pageUuidStr)?.cancel()
        if (pageUuidStr in observationJobs) return

        observationJobs[pageUuidStr] = scope.launch {
            // Skip disk load if blocks are already in the state cache (e.g. re-navigation after unobservePage).
            // unobservePage keeps blocks in _blocks so back-navigation is instant without a disk round-trip.
            val alreadyCached = _blocks.value[pageUuidStr]?.isNotEmpty() == true
            if (!isContentLoaded && !alreadyCached) {
                _loadingPageUuids.update { it + pageUuidStr }
                try {
                    graphLoader.loadFullPage(pageUuidStr)
                } finally {
                    _loadingPageUuids.update { it - pageUuidStr }
                }
            }

            val source = invalidationSource
            if (source != null) {
                // Push path — events arrive from the actor after each hot-path write.
                // BlocksWritten: full list (structural ops: delete, merge) — merged with dirty-set.
                // Patch variants: single-field mutations applied in-place — except
                // BlockPropertiesPatched on a cache miss, which awaits a DB re-pull (see
                // applyPropertiesPatch) rather than dropping the patch.
                // Use collect (not collectLatest) — applying updates is instant in the common
                // case; cancellation mid-apply would leave _blocks partially updated. Rapid edits
                // are serialized by the actor queue so no stacking occurs.
                pushSource?.let { push ->
                    launch {
                        push.collect { event ->
                            when (event) {
                                is BlockUpdateEvent.BlocksWritten -> {
                                    if (event.pageUuid != pageUuid) return@collect
                                    _blocks.update { current ->
                                        val localBlocks = current[pageUuidStr] ?: emptyList()
                                        // The event may have waited here while a later edit was written: that edit's own
                                        // confirmation is still behind it in this queue.
                                        val unconfirmed = _pendingContentWriteCounts.value.keys
                                        current + (pageUuidStr to mergeBlocks(localBlocks, event.blocks, alsoAhead = unconfirmed))
                                    }
                                }
                                is BlockUpdateEvent.BlockContentPatched -> {
                                    if (event.pageUuid != pageUuid) return@collect
                                    applyContentPatch(pageUuidStr, event.blockUuid, event.newContent)
                                }
                                is BlockUpdateEvent.BlockReplaced -> {
                                    if (event.pageUuid != pageUuid) return@collect
                                    applyBlockReplace(pageUuidStr, event.block)
                                }
                                is BlockUpdateEvent.BlockPropertiesPatched -> {
                                    if (event.pageUuid != pageUuid) return@collect
                                    applyPropertiesPatch(pageUuid, event.blockUuid, event.properties)
                                }
                                is BlockUpdateEvent.PagesInvalidated -> { /* not consumed here */ }
                            }
                        }
                    }
                }

                // Invalidation-driven path: initial pull + re-query on targeted signals.
                // collectLatest cancels any in-flight re-query when the next signal arrives,
                // so rapid-fire edits on the same page don't stack up concurrent DB reads.
                // When pushSource is active, invalidation signals arrive only for paths without
                // a push payload (SaveBlocks, SaveBlocksDiff, processExecute wildcard).
                pullBlocksForPage(pageUuid)
                source.collectLatest { invalidatedUuids ->
                    val wildcard = DatabaseWriteActor.WILDCARD_PAGE_UUID
                    if (pageUuid in invalidatedUuids || wildcard in invalidatedUuids) {
                        pullBlocksForPage(pageUuid)
                    }
                }
            } else {
                // Fallback: standing subscription (used when no actor is wired — in-memory / tests).
                blockRepository.getBlocksForPage(pageUuid).collect { result ->
                    val incomingBlocks = result.getOrNull() ?: emptyList()
                    _blocks.update { current ->
                        val localBlocks = current[pageUuidStr] ?: emptyList()
                        val merged = mergeBlocks(localBlocks, incomingBlocks)
                        current + (pageUuidStr to merged)
                    }
                }
            }
        }
    }

    /**
     * Schedule cancellation of the page observation after a 5-second keepalive window.
     *
     * If [observePage] is called again within the window the pending cancellation is cancelled
     * and the existing observation job reused — zero cold-start latency on quick back-navigation.
     * After the window expires the observation job is cancelled and dirty entries are cleared;
     * blocks remain in [_blocks] as a stale cache for instant first-paint on slower re-navigation.
     */
    fun unobservePage(pageUuid: PageUuid) {
        val pageUuidStr = pageUuid.value
        _activePageUuids.update { it - pageUuidStr }
        pendingUnobserve.remove(pageUuidStr)?.cancel()
        pendingUnobserve[pageUuidStr] = scope.launch {
            delay(5_000)
            pendingUnobserve.remove(pageUuidStr)
            observationJobs.remove(pageUuidStr)?.cancel()
            val blockUuids = _blocks.value[pageUuidStr]?.map { it.uuid.value } ?: emptyList()
            _dirtyBlocks.update { m -> m - blockUuids.toSet() }
            _pendingContentWriteCounts.update { m -> m - blockUuids.toSet() }
            outstandingWrites.update { m -> m - blockUuids.toSet() }
            textEdits.update { it.copy(lastEdit = it.lastEdit - blockUuids.toSet(), joinedAway = it.joinedAway.filterKeys { line -> line in it.inFlight }) }
            deferredForeign.update { m -> m - blockUuids.toSet() }
        }
    }

    /** Evict in-memory caches for [pageUuid] when an external file change fires. */
    fun cacheEvictPage(pageUuid: PageUuid) {
        scope.launch {
            blockRepository.cacheEvictPage(pageUuid)
        }
    }

    /**
     * Merge incoming DB blocks with local state using dirty-set semantics.
     * Dirty blocks keep their local version; clean blocks accept the DB version.
     * Pending new blocks (optimistically inserted, DB write still in-flight) are
     * preserved at the end of the list so they don't disappear on reactive re-emissions.
     *
     * [mark] is [textEdits] from before the blocks were read. The dirty versions alone cannot protect a keystroke: the
     * database counts a split or a merge that the editor's numbering does not, so its older text can carry the higher version.
     */
    private fun mergeBlocks(
        localBlocks: List<Block>,
        incomingBlocks: List<Block>,
        mark: TextEdits = textEdits.value,
        alsoAhead: Set<String> = emptySet(),
    ): List<Block> {
        // A block whose text arrives as it is here has caught up, also when its write has yet to return: treating it as
        // ahead would leave it marked unsaved with no later emission to clear the mark.
        val local = localBlocks.associateBy { it.uuid }
        val caughtUp = incomingBlocks.filter { local[it.uuid]?.content == it.content }.mapTo(HashSet()) { it.uuid.value }
        val edits = textEdits.value
        val ahead = edits.aheadOf(mark) + alsoAhead - caughtUp
        val joinedAway = edits.joinedAwaySince(mark).filterTo(HashSet()) { BlockUuid(it) !in local }
        val result = BlockTreeAlgorithms.mergeBlocks(
            localBlocks = localBlocks,
            incomingBlocks = if (joinedAway.isEmpty()) {
                incomingBlocks
            } else {
                // Read before the join was written: its line is gone, and that line's children have moved already.
                incomingBlocks.filter { it.uuid.value !in joinedAway }
                    .map { if (it.parentUuid?.value in joinedAway) local[it.uuid] ?: it else it }
            },
            dirtyBlocks = _dirtyBlocks.value + ahead.associateWith { Long.MAX_VALUE },
            pendingNewBlockUuids = pendingNewBlockUuids.value,
        )
        if (result.clearedDirtyUuids.isNotEmpty()) {
            _dirtyBlocks.update { it - result.clearedDirtyUuids }
        }
        return result.mergedBlocks
    }

    // ---- In-place patch helpers (Phase 3 push path) ----
    // Apply dirty-set semantics: a block with a pending unconfirmed local edit (dirtyVersion >
    // block.version) keeps its local content; confirmed or clean blocks accept the patched value.

    /**
     * Confirmation that a content write issued by [applyContentChange] has landed in the DB.
     *
     * Deliberately does NOT apply the event's content to [_blocks]: the block's DB row has its own
     * independent version counter (`version = version + 1` in SQL), so this confirmation cannot
     * be matched against the UI-local keystroke version that [_dirtyBlocks] tracks, and a
     * confirmation for an older keystroke can arrive after a newer keystroke's optimistic update
     * already landed. [_blocks] already holds the correct (possibly newer) optimistic content;
     * this only clears the dirty flag, and only once every content write issued for the block has
     * been confirmed (or otherwise accounted for — see [decrementPendingContentWrite]'s callers).
     */
    private fun applyContentPatch(pageUuidStr: String, blockUuid: BlockUuid, newContent: String) {
        val uuidStr = blockUuid.value
        // No local write in flight and no unconfirmed edit: this patch came from another writer.
        val ownLate = takeOutstanding(uuidStr, newContent)
        val pending = uuidStr in _pendingContentWriteCounts.value
        val dirty = uuidStr in _dirtyBlocks.value
        if (!ownLate && !pending && !dirty) {
            adoptForeignTableContent(pageUuidStr, blockUuid, newContent)
            return
        }
        // Confirmation of one of our writes after the pending count drained: nothing left to account for.
        if (ownLate && !pending && !dirty) return
        if (decrementPendingContentWrite(uuidStr) > 0) return
        _dirtyBlocks.update { it - uuidStr }
    }

    /**
     * A foreign write to a table block must reach [_blocks]: otherwise a later commit of content equal
     * to our stale copy is dropped by [applyBlockContentUpdate]'s equality guard (P5-3). Other block
     * kinds keep ignoring patches they did not issue. While the raw editor has the block open it is not swapped
     * under the cursor; the edit is remembered and re-applied by [flushDeferredForeign] when editing ends.
     */
    private fun adoptForeignTableContent(pageUuidStr: String, blockUuid: BlockUuid, newContent: String) {
        if (_editingBlockUuid.value == blockUuid) {
            val local = _blocks.value[pageUuidStr]?.firstOrNull { it.uuid == blockUuid }?.content ?: return
            deferredForeign.update {
                if (local == newContent) {
                    it - blockUuid.value // the other writer restored what the editor shows: nothing is held back
                } else {
                    it + (blockUuid.value to ((it[blockUuid.value]?.first ?: local) to newContent))
                }
            }
            return
        }
        var adopted = false
        _blocks.update { current ->
            adopted = false
            val pageBlocks = current[pageUuidStr] ?: return@update current
            val idx = pageBlocks.indexOfFirst { it.uuid == blockUuid }
            if (idx < 0) return@update current
            val local = pageBlocks[idx]
            if (local.content == newContent) return@update current
            val isTable = TableParser.parse(newContent) is TableParseResult.Parsed ||
                TableParser.parse(local.content) is TableParseResult.Parsed
            if (!isTable) return@update current
            adopted = true
            current + (pageUuidStr to pageBlocks.toMutableList().also { it[idx] = local.copy(content = newContent) })
        }
        // A foreign write landed after our earlier writes: their lost confirmations must not swallow later foreign edits.
        if (adopted) outstandingWrites.update { it - blockUuid.value }
    }

    /** Dirty-set conflict resolution shared by the block-replace and properties-patch merge paths:
     * a pending unconfirmed local edit newer than [incomingVersion] wins ([onKeepLocal]); otherwise
     * the dirty flag is cleared and the incoming value is accepted ([onAccept]). */
    private fun <T> resolveDirtyConflict(uuid: BlockUuid, incomingVersion: Long, onKeepLocal: () -> T, onAccept: () -> T): T {
        val dirtyVersion = _dirtyBlocks.value[uuid.value]
        if (dirtyVersion != null && dirtyVersion > incomingVersion) return onKeepLocal()
        _dirtyBlocks.update { it - uuid.value }
        return onAccept()
    }

    /** Merges [incoming] into [pageBlocks]: reconciles it against a matching existing block, or
     * appends it if none matches — a block inserted from outside this page's own edit path (e.g.
     * voice capture appending via JournalService.appendBlockToPage -> DatabaseWriteActor.saveBlock)
     * has no existing entry to replace and must not be silently dropped. */
    private fun mergeIncomingBlock(pageBlocks: List<Block>, incoming: Block): List<Block> {
        val result = BlockTreeAlgorithms.mergeIncomingBlock(
            pageBlocks = pageBlocks,
            incoming = incoming,
            dirtyBlocks = _dirtyBlocks.value,
        )
        if (result.clearedDirtyUuids.isNotEmpty()) {
            _dirtyBlocks.update { it - result.clearedDirtyUuids }
        }
        return result.mergedBlocks
    }

    private fun applyBlockReplace(pageUuidStr: String, incoming: Block) {
        _blocks.update { current ->
            val pageBlocks = current[pageUuidStr] ?: return@update current
            current + (pageUuidStr to mergeIncomingBlock(pageBlocks, incoming))
        }
    }

    /** Reconciles a properties-only patch onto the block in [pageBlocks] matching [blockUuid],
     * via [resolveDirtyConflict]; other blocks pass through unchanged. */
    private fun reconcilePropertiesForBlock(pageBlocks: List<Block>, blockUuid: BlockUuid, properties: Map<String, String>): List<Block> =
        pageBlocks.map { block ->
            if (block.uuid != blockUuid) block
            else resolveDirtyConflict(block.uuid, block.version, onKeepLocal = { block }, onAccept = { block.copy(properties = properties) })
        }

    /** Applies a properties-only patch, re-pulling the page from DB on a cache miss instead of
     * dropping it (unlike [applyBlockReplace], there's no content/position here to synthesize a
     * new [Block] from). The hit/miss decision happens inside the single [_blocks] update, not a
     * separate check before it — that would let a concurrent write remove the block in between and
     * silently drop the patch. Any future patch-only event must follow the same rule. */
    private suspend fun applyPropertiesPatch(pageUuid: PageUuid, blockUuid: BlockUuid, properties: Map<String, String>) {
        val pageUuidStr = pageUuid.value
        var missed = false
        _blocks.update { current ->
            val pageBlocks = current[pageUuidStr] ?: emptyList()
            missed = pageBlocks.none { it.uuid == blockUuid }
            if (missed) return@update current
            current + (pageUuidStr to reconcilePropertiesForBlock(pageBlocks, blockUuid, properties))
        }
        if (missed) pullBlocksForPage(pageUuid)
    }

    fun blocksForPage(pageUuid: String): List<Block> =
        _blocks.value[pageUuid] ?: emptyList()

    // ---- Editing focus management ----

    override fun requestEditBlock(blockUuid: BlockUuid?, cursorIndex: Int?) {
        // The field reports its selection a frame later; until then the asked-for cursor is the best answer there is.
        if (cursorIndex != null) _editingSelectionRange.value = cursorIndex..cursorIndex
        else if (blockUuid == null || blockUuid != _editingBlockUuid.value) _editingSelectionRange.value = null
        val previous = _editingBlockUuid.value
        _editingBlockUuid.value = blockUuid
        _editingCursorIndex.value = cursorIndex
        if (previous != null && previous != blockUuid) flushDeferredForeign(previous)
    }

    /**
     * Applies a foreign table edit that was held back while [blockUuid] was being edited, unless the user changed the
     * block meanwhile (their text is then the last writer and the held edit is obsolete).
     */
    // Not serialized with in-flight keystroke coroutines on purpose: if one has not reached applyContentChange yet, the
    // held edit is adopted first and the keystroke then overwrites _blocks and the DB with the user's text, the same
    // last-writer result as without the flush (the typed text derives from the editor, which never showed the foreign
    // edit). Only that keystroke's undo entry differs: it restores the foreign content the DB really held, not the older
    // text. No write is lost, and noteWriteIssued discards any held edit once a write is issued.
    private fun flushDeferredForeign(blockUuid: BlockUuid) {
        val held = deferredForeign.value[blockUuid.value] ?: return
        deferredForeign.update { it - blockUuid.value }
        val (pageUuidStr, local) = _blocks.value.entries
            .firstNotNullOfOrNull { (page, blocks) -> blocks.firstOrNull { it.uuid == blockUuid }?.let { page to it } } ?: return
        val untouched = local.content == held.first &&
            blockUuid.value !in _pendingContentWriteCounts.value && blockUuid.value !in _dirtyBlocks.value
        if (untouched) adoptForeignTableContent(pageUuidStr, blockUuid, held.second)
    }

    override fun updateEditingSelection(range: IntRange?) {
        _editingSelectionRange.value = range
    }

    /**
     * Stops editing only if [blockUuid] is still the currently-editing block.
     * Safe to call from focus-loss handlers: if focus was already transferred
     * programmatically to a different block, this is a no-op.
     */
    override fun stopEditingBlock(blockUuid: BlockUuid) {
        if (_editingBlockUuid.value == blockUuid) {
            _editingBlockUuid.value = null
            _editingCursorIndex.value = null
            flushDeferredForeign(blockUuid)
        }
    }

    override fun toggleBlockCollapse(blockUuid: BlockUuid) {
        val uuidStr = blockUuid.value
        _collapsedBlockUuids.update { collapsed ->
            if (uuidStr in collapsed) collapsed - uuidStr else collapsed + uuidStr
        }
    }

    // ---- Block content operations ----

    /**
     * Looks up [blockUuid] in the in-memory optimistic state first, falling back to a DB read
     * only if it isn't cached there. The DB can lag behind [_blocks] by up to the debounce
     * window, so any operation that reads-then-derives new content from a block (insert,
     * append, link, split, etc.) must go through this rather than a bare DB fetch, or it risks
     * silently overwriting unsaved edits with a stale snapshot.
     */
    private suspend fun findBlockOrNull(blockUuid: BlockUuid): Block? =
        _blocks.value.values.firstNotNullOfOrNull { page -> page.find { it.uuid == blockUuid } }
            ?: blockRepository.getBlockByUuid(blockUuid).first().getOrNull()

    // Per-block mutex guarding the read-modify-write sequence in the text/link insertion
    // helpers below. Without this, two calls for the same block fired in quick succession
    // (e.g. accepting two suggested tags before the first one's _blocks update lands) both
    // read the same pre-insertion content and race to overwrite _blocks — the second write
    // wins and silently drops the first insertion. Mirrors GraphLoader.getFileLock's
    // guard-mutex + plain-map keyed-lock pattern.
    //
    // KNOWN LIMITATION: this mutex only serializes insertTextAtCursor / appendToBlock /
    // insertLinkAtCursor / replaceSelectionWithLink / addNewBlock / splitBlock against each
    // other. It does NOT serialize them against updateBlockContent's direct callers — notably
    // the per-keystroke onContentChange path in PageView.kt / JournalsView.kt — so a user typing
    // while one of these helpers is landing can still race with it. Closing that gap requires
    // wrapping the keystroke path in the same mutex and has its own latency/UX tradeoffs; it is
    // tracked as follow-up work, not addressed here. applyContentChange's version guard (below)
    // prevents the specific symptom this caused — a stale write silently reverting already-typed
    // text — by refusing to apply an update whose version is behind what's already stored, but it
    // does not merge concurrent edits, so a race still drops one side's content.
    private val contentMutationMutexGuard = Mutex()
    private val contentMutationMutexes = mutableMapOf<String, Mutex>()

    private suspend fun contentMutationMutex(blockUuid: BlockUuid): Mutex =
        contentMutationMutexGuard.withLock { contentMutationMutexes.getOrPut(blockUuid.value) { Mutex() } }

    /** Where the cursor is now. The index is where editing was last asked to start, and typing leaves it behind. */
    private fun liveCursor(blockUuid: BlockUuid): Int? =
        _editingSelectionRange.value?.last?.takeIf { _editingBlockUuid.value == blockUuid }

    /**
     * Inserts [text] at the cursor position for the given block.
     * Used for image attachment markdown insertion (`![alt](path)`).
     *
     * [overrideCursorIndex] should be captured by the caller *before* any dialog opens.
     * When non-null it takes precedence over the stored cursor index.
     */
    override fun insertTextAtCursor(blockUuid: BlockUuid, text: String, overrideCursorIndex: Int?) {
        scope.launch {
            contentMutationMutex(blockUuid).withLock {
                val block = findBlockOrNull(blockUuid) ?: return@withLock
                val cursor = overrideCursorIndex ?: liveCursor(blockUuid) ?: _editingCursorIndex.value ?: block.content.length
                val safePos = cursor.coerceIn(0, block.content.length)
                val newContent = block.content.substring(0, safePos) + text + block.content.substring(safePos)
                val newVersion = block.version + 1
                applyBlockContentUpdate(blockUuid, newContent, newVersion, cursor = safePos + text.length)
            }
        }
    }

    /**
     * Append [text] to the end of the block's current content.
     * Safe to call from a non-editing context (no active cursor required), and safe to call
     * repeatedly in quick succession for the same block — each append is serialized behind
     * [contentMutationMutex] and always appends to the *current* end, not a snapshot taken
     * before an earlier pending append landed.
     */
    fun appendToBlock(blockUuid: BlockUuid, text: String) {
        scope.launch {
            contentMutationMutex(blockUuid).withLock {
                val block = findBlockOrNull(blockUuid) ?: return@withLock
                val safePos = block.content.length
                val newContent = block.content + text
                val newVersion = block.version + 1
                applyBlockContentUpdate(blockUuid, newContent, newVersion, cursor = safePos + text.length)
            }
        }
    }

    /**
     * Inserts [[pageName]] at the cursor position for the given block.
     *
     * [overrideCursorIndex] should be captured by the caller *before* any dialog opens
     * (opening a dialog nulls [_editingCursorIndex] via focus-loss → [stopEditingBlock]).
     * When non-null it takes precedence over the stored cursor index.
     */
    override fun insertLinkAtCursor(blockUuid: BlockUuid, pageName: String, overrideCursorIndex: Int?) {
        scope.launch {
            contentMutationMutex(blockUuid).withLock {
                val block = findBlockOrNull(blockUuid) ?: return@withLock
                val cursor = overrideCursorIndex ?: liveCursor(blockUuid) ?: _editingCursorIndex.value ?: block.content.length
                val linkText = "[[${pageName.trim()}]]"
                val safePos = cursor.coerceIn(0, block.content.length)
                val newContent = block.content.substring(0, safePos) + linkText + block.content.substring(safePos)
                val newVersion = block.version + 1
                applyBlockContentUpdate(blockUuid, newContent, newVersion, cursor = safePos + linkText.length)
            }
        }
    }

    /**
     * Replaces the text in [selectionStart]..[selectionEnd] with [[pageName]].
     * Falls back to [insertLinkAtCursor] when start >= end (no real selection).
     */
    override fun replaceSelectionWithLink(
        blockUuid: BlockUuid,
        selectionStart: Int,
        selectionEnd: Int,
        pageName: String,
    ) {
        if (selectionStart >= selectionEnd) {
            insertLinkAtCursor(blockUuid, pageName, overrideCursorIndex = selectionStart)
            return
        }
        scope.launch {
            contentMutationMutex(blockUuid).withLock {
                val block = findBlockOrNull(blockUuid) ?: return@withLock
                // A phone's word selection often ends with the space after the word: that space stays outside the link.
                val selected = block.content.substring(
                    selectionStart.coerceIn(0, block.content.length),
                    selectionEnd.coerceIn(0, block.content.length),
                )
                val blank = selected.isBlank()
                val safeStart = selectionStart.coerceIn(0, block.content.length) +
                    if (blank) 0 else selected.length - selected.trimStart().length
                val safeEnd = safeStart + if (blank) selected.length else selected.trim().length
                val linkText = "[[${pageName.trim()}]]"
                val newContent = block.content.substring(0, safeStart) + linkText + block.content.substring(safeEnd)
                val newVersion = block.version + 1
                applyBlockContentUpdate(blockUuid, newContent, newVersion, cursor = safeStart + linkText.length)
            }
        }
    }

    /**
     * Single entry point for the link picker result: replaces a real selection or
     * falls back to cursor insertion. Callers should capture [selectionRange] and
     * [overrideCursorIndex] **before** the picker dialog opens.
     */
    override fun acceptLinkPickerResult(
        blockUuid: BlockUuid,
        pageName: String,
        selectionRange: IntRange?,
        overrideCursorIndex: Int?,
    ) {
        if (selectionRange != null && selectionRange.first < selectionRange.last) {
            replaceSelectionWithLink(blockUuid, selectionRange.first, selectionRange.last, pageName)
        } else {
            insertLinkAtCursor(blockUuid, pageName, overrideCursorIndex = overrideCursorIndex)
        }
    }

    /**
     * Persist updated properties for a block (e.g. flashcard review state).
     * Saves to DB, updates local in-memory state, and queues a disk write so
     * the markdown file reflects the new `key:: value` property lines.
     */
    fun updateBlockProperties(blockUuid: BlockUuid, newProperties: Map<String, String>): Job = scope.launch {
        val uuidStr = blockUuid.value
        val pageUuid = _blocks.value.entries.find { (_, blocks) -> blocks.any { it.uuid == blockUuid } }?.key
            ?: blockRepository.getBlockByUuid(blockUuid).first().getOrNull()?.pageUuid?.value
            ?: return@launch
        val propsResult = writePropertiesOnly(blockUuid, newProperties, PageUuid(pageUuid))
        if (propsResult.isLeft()) {
            logger.warn("updateBlockProperties: DB write failed for $uuidStr — properties live in-memory only")
        }
        _blocks.update { current ->
            val newBlocks = current.toMutableMap()
            val pageBlocks = newBlocks[pageUuid]?.toMutableList() ?: return@update current
            val idx = pageBlocks.indexOfFirst { it.uuid == blockUuid }
            if (idx >= 0) pageBlocks[idx] = pageBlocks[idx].copy(properties = newProperties)
            newBlocks[pageUuid] = pageBlocks
            newBlocks
        }
        queueDiskSave(pageUuid)
    }

    /**
     * Optimistically update block content. Updates local state immediately,
     * marks the block as dirty, and persists to DB asynchronously.
     *
     * Undispatched, so that by the time this returns a loaded block holds the new text and its write is queued:
     * keystrokes apply in the order they were typed, and a command that follows them (Enter, a link from the picker)
     * reads what was typed rather than what the database had caught up with.
     *
     * Does not acquire the per-block lock itself — callers that already hold it
     * (insertTextAtCursor, insertLinkAtCursor, replaceSelectionWithLink) call
     * [applyBlockContentUpdate] directly instead of going through this Job-launching entry
     * point (see the KNOWN LIMITATION note above [contentMutationMutex]).
     */
    override fun updateBlockContent(
        blockUuid: BlockUuid,
        newContent: String,
        newVersion: Long,
        restoreEditFocus: Boolean,
    ): Job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
        applyBlockContentUpdate(blockUuid, newContent, newVersion, restoreEditFocus)
    }

    /** The text of a loaded block as of now, typed text included; a composed copy can be a frame behind. */
    fun contentOf(blockUuid: BlockUuid): String? =
        _blocks.value.values.firstNotNullOfOrNull { page -> page.find { it.uuid == blockUuid } }?.content

    /** Saves [newContent] for a line that is not necessarily open, so undoing it does not open the editor either. */
    fun linkInBlock(blockUuid: BlockUuid, newContent: String): Job =
        updateBlockContent(blockUuid, newContent, newVersion = 0, restoreEditFocus = false)

    /**
     * Replaces the block's text with [newContent] on behalf of something that saw it as [expected], such as an accepted
     * suggestion. False, and no change, when the text has moved on since.
     */
    suspend fun replaceContentIfUnchanged(blockUuid: BlockUuid, expected: String, newContent: String): Boolean =
        contentMutationMutex(blockUuid).withLock {
            catchUpIfLeft(blockUuid)
            val block = findBlockOrNull(blockUuid)
            if (block?.content != expected) return@withLock false
            applyBlockContentUpdate(blockUuid, newContent, block.version + 1, restoreEditFocus = false)
            true
        }

    /**
     * Core body of [updateBlockContent]: read-check-apply-record, extracted so the
     * mutex-guarded insertion helpers ([insertTextAtCursor], [appendToBlock],
     * [insertLinkAtCursor], [replaceSelectionWithLink]) can call it directly as a plain suspend
     * function from inside their own `withLock` block, instead of launching a sibling [Job] via
     * [updateBlockContent] and `.join()`-ing it. A sibling job runs outside the mutex-holding
     * coroutine: cancellation of the outer coroutine while suspended in `.join()` releases the
     * mutex via `withLock`'s finally but leaves the inner write running unguarded, and
     * `Job.join()` (unlike `Deferred.await()`) never rethrows the child's failure. Calling this
     * directly keeps the write in the same coroutine that holds the mutex, so cancellation and
     * exceptions propagate normally.
     */
    private suspend fun applyBlockContentUpdate(
        blockUuid: BlockUuid,
        newContent: String,
        newVersion: Long,
        restoreEditFocus: Boolean = true,
        cursor: Int? = null,
    ) {
        val block = findBlockOrNull(blockUuid) ?: return
        val oldContent = block.content
        val oldVersion = block.version
        if (oldContent == newContent) return

        // Table commits may pass a stale lower bound; mint a version the in-memory guard accepts.
        val appliedVersion = if (restoreEditFocus) newVersion else maxOf(newVersion, oldVersion + 1)

        // Recorded before the write is awaited, so that undo steps back in the order things were typed.
        record(
            undo = {
                restoreContent(blockUuid, oldContent, oldVersion, endOfChange(newContent, oldContent).takeIf { restoreEditFocus })
            },
            redo = {
                restoreContent(blockUuid, newContent, appliedVersion, endOfChange(oldContent, newContent).takeIf { restoreEditFocus })
            }
        )
        applyContentChange(blockUuid, newContent, appliedVersion, cursor)
    }

    /** Where in [to] the part that differs from [from] ends: the cursor belongs there after an undo or redo. */
    private fun endOfChange(from: String, to: String): Int {
        val prefix = from.commonPrefixWith(to).length
        return to.length - from.substring(prefix).commonSuffixWith(to.substring(prefix)).length
    }

    /** Puts [content] back as a new edit: with its own old version, [applyContentChange] would refuse it as stale. */
    private suspend fun restoreContent(blockUuid: BlockUuid, content: String, minVersion: Long, cursor: Int?) {
        catchUpIfLeft(blockUuid)
        applyContentChange(blockUuid, content, (findBlockOrNull(blockUuid)?.version ?: minVersion) + 1, cursor)
    }

    /**
     * A page that was left stays in memory, but nothing keeps it up to date there. An edit to it from elsewhere saves the
     * whole page, so without this it would write the old copy over what a sync has changed since.
     */
    private suspend fun catchUpIfLeft(blockUuid: BlockUuid) {
        val page = _blocks.value.entries.firstOrNull { (_, blocks) -> blocks.any { it.uuid == blockUuid } }?.key ?: return
        if (page !in observationJobs) pullBlocksForPage(PageUuid(page))
    }

    /**
     * Core optimistic update: update local state, mark dirty, persist to DB,
     * and queue a debounced disk write. The [cursor] is asked for along with the text, not after the write:
     * by then more may have been typed.
     */
    private suspend fun applyContentChange(blockUuid: BlockUuid, content: String, version: Long, cursor: Int? = null) {
        val uuidStr = blockUuid.value
        val block = findBlockOrNull(blockUuid)
            ?: run {
                logger.warn("applyContentChange: block $uuidStr not found — content update dropped")
                return
            }

        // Mark dirty BEFORE saving so the observer merge keeps our version. maxOf guards against
        // out-of-order keystroke coroutines: each keystroke's updateBlockContent runs in its own
        // scope.launch on a multi-threaded dispatcher, so a later keystroke's coroutine can reach
        // this line before an earlier one's — most visible on Android where the IME fires several
        // onValueChange calls per composition update. Without the guard the dirty marker (and the
        // _blocks entry below) can regress to an older version, which is what surfaces as typed
        // text jumping back / getting erased mid-edit.
        _dirtyBlocks.update { it + (uuidStr to maxOf(it[uuidStr] ?: 0L, version)) }
        _pendingContentWriteCounts.update { it + (uuidStr to ((it[uuidStr] ?: 0) + 1)) }
        noteWriteIssued(uuidStr, block.content, content)
        noteTextEdit(uuidStr)

        // Before the write, which can wait behind a bulk load: until this is done, the screen and every command that
        // reads the block see the text from before the edit.
        _blocks.update { current ->
            val newBlocks = current.toMutableMap()
            val pageBlocks = newBlocks[block.pageUuid.value]?.toMutableList() ?: return@update current
            val idx = pageBlocks.indexOfFirst { it.uuid == blockUuid }
            // Same out-of-order guard as above: never let a stale (lower-version) keystroke
            // coroutine overwrite content a later keystroke already applied.
            if (idx >= 0 && pageBlocks[idx].version <= version) {
                pageBlocks[idx] = pageBlocks[idx].copy(content = content, version = version)
            }
            newBlocks[block.pageUuid.value] = pageBlocks
            newBlocks
        }

        if (cursor != null) requestEditBlock(blockUuid, cursor)

        val t0 = dev.stapler.stelekit.performance.HistogramWriter.epochMs()
        val writeResult = try {
            writeContentOnly(blockUuid, content, block.pageUuid)
        } finally {
            noteTextWritten(uuidStr)
        }
        histogramWriter?.record("editor_input", dev.stapler.stelekit.performance.HistogramWriter.epochMs() - t0)
        if (writeResult.isLeft()) {
            logger.warn("applyContentChange: DB write failed for $uuidStr — content lives in-memory only")
            // No BlockContentPatched confirmation will arrive for a failed write (the actor only
            // emits it on success) — account for it directly so the pending-write count doesn't
            // get stuck waiting for a confirmation that will never come.
            decrementPendingContentWrite(uuidStr)
            takeOutstanding(uuidStr, content)
        } else if (block.pageUuid.value !in observationJobs) {
            // Nobody listens for this page's confirmations, and the write has returned: this is the confirmation.
            applyContentPatch(block.pageUuid.value, blockUuid, content)
        }

        // Queue debounced disk write
        queueDiskSave(block.pageUuid.value)
    }

    /**
     * Queue a debounced disk write for a page. Uses the optimistic local state
     * (not DB) so the latest edits are always included.
     */
    private suspend fun queueDiskSave(pageUuid: String) {
        if (graphWriter == null || pageRepository == null) return
        val graphPath = graphPathProvider()?.takeIf { it.value.isNotEmpty() } ?: return

        diskWriteDebounce.debounce("disk-$pageUuid") {
            val page = pageRepository.getPageByUuid(PageUuid(pageUuid)).first().getOrNull() ?: return@debounce
            // Use local optimistic state, not DB, to get the latest content
            val blocks = _blocks.value[pageUuid] ?: blockRepository.getBlocksForPage(PageUuid(pageUuid)).first().getOrNull() ?: emptyList()
            graphWriter.queueSave(page, blocks, graphPath)
        }
    }

    /**
     * Public: queue a debounced disk write for [pageUuid].
     * Used by StelekitViewModel for conflict resolution.
     */
    suspend fun queuePageSave(pageUuid: String) = queueDiskSave(pageUuid)

    /**
     * Returns true if a debounced disk write is pending for [pageUuid].
     *
     * Covers two sequential windows:
     * 1. BlockStateManager's own 300ms debounce (diskWriteDebounce is pending).
     * 2. GraphWriter's 500ms debounce (graphWriter.hasPendingForPage is true) — the
     *    BlockStateManager entry is already gone but the write hasn't landed on disk.
     *
     * Both windows must be covered so an external change arriving in either cannot
     * silently overwrite local content.
     */
    suspend fun hasPendingDiskWrite(pageUuid: String): Boolean =
        diskWriteDebounce.hasPending("disk-$pageUuid") ||
        (graphWriter?.hasPendingForPage(PageUuid(pageUuid)) == true)

    /**
     * Returns true if the [DatabaseWriteActor] has pending writes (structural ops in queue
     * or in-flight). Returns false when no actor is configured (in-memory/test path).
     *
     * Used by conflict detection: an external file change arriving while a split/merge is
     * in the actor queue must trigger the conflict dialog rather than silently overwriting
     * local data.
     */
    val hasActorPendingWrites: Boolean
        get() = writeActor?.hasPendingWrites ?: false

    /**
     * Cancel any pending debounced disk write for [pageUuid] without executing it.
     *
     * Cancels both the BlockStateManager debounce AND any queued GraphWriter job so
     * neither window can overwrite the disk content after a conflict dialog is shown.
     */
    suspend fun cancelPendingDiskSave(pageUuid: String) {
        diskWriteDebounce.cancel("disk-$pageUuid")
        graphWriter?.cancelPendingForPage(PageUuid(pageUuid))
    }

    /**
     * Public: write [pageUuid] to disk immediately (no debounce).
     * Used by StelekitViewModel for journal initialisation and conflict resolution.
     */
    suspend fun savePageNow(pageUuid: String) {
        if (graphWriter == null || pageRepository == null) return
        val graphPath = graphPathProvider()?.takeIf { it.value.isNotEmpty() } ?: return
        val page = pageRepository.getPageByUuid(PageUuid(pageUuid)).first().getOrNull() ?: return
        // Use local blocks only if non-empty. An empty list may be transient (the brief window
        // between deleteBlocksForPage and saveBlocks in parseAndSavePage), so fall back to the DB
        // to avoid writing empty content to disk.
        val localBlocks = _blocks.value[pageUuid]
        val blocks = if (localBlocks?.isNotEmpty() == true) {
            localBlocks
        } else {
            blockRepository.getBlocksForPage(PageUuid(pageUuid)).first().getOrNull() ?: emptyList()
        }
        graphWriter.savePage(page, blocks, graphPath)
    }

    /**
     * Flush all pending disk writes immediately. Call on app shutdown.
     */
    suspend fun flush() {
        diskWriteDebounce.flushAll()
        graphWriter?.flush()
    }

    // ---- Structural block operations ----

    private suspend fun getPageUuidForBlock(blockUuid: BlockUuid): String? {
        return _blocks.value.entries
            .find { (_, blocks) -> blocks.any { it.uuid == blockUuid } }
            ?.key
            ?: blockRepository.getBlockByUuid(blockUuid).first().getOrNull()?.pageUuid?.value
    }

    /**
     * The page to go back to on undo: as the database holds it, with any text typed ahead of it. While a new, split or joined
     * line still waits for the database, only memory has the page as the person sees it.
     */
    private suspend fun takePageSnapshot(pageUuid: String): List<Block> {
        val shown = blocksForPage(pageUuid)
        val waiting = pendingNewBlockUuids.value
        if (shown.any { it.uuid.value in waiting } || textEdits.value.isJoining(pageUuid)) return shown
        val mark = textEdits.value
        val stored = blockRepository.getBlocksForPage(PageUuid(pageUuid)).first().getOrNull() ?: emptyList()
        return BlockTreeAlgorithms.mergeBlocks(
            localBlocks = blocksForPage(pageUuid),
            incomingBlocks = stored,
            dirtyBlocks = textEdits.value.aheadOf(mark).associateWith { Long.MAX_VALUE },
            pendingNewBlockUuids = emptySet(),
        ).mergedBlocks
    }

    /** Each line after its parent and its left neighbour, since the database refuses a line that names one it does not have. */
    private fun inSaveOrder(blocks: List<Block>): List<Block> {
        val saved = HashSet<BlockUuid>()
        return BlockSorter.sort(blocks).map { block ->
            saved += block.uuid
            if (block.leftUuid == null || block.leftUuid in saved) block else block.copy(leftUuid = null)
        }
    }

    @OptIn(DirectRepositoryWrite::class)
    private suspend fun restorePageToSnapshot(pageUuid: String, snapshot: List<Block>) {
        val snapshotUuids = snapshot.map { it.uuid }.toSet()
        val mark = textEdits.value
        var success = true
        suspend fun restore() {
            // Looked up here, behind every write queued earlier: one of those may have added a line.
            val current = blockRepository.getBlocksForPage(PageUuid(pageUuid)).first()
                .onLeft { logger.error("restorePageToSnapshot: could not read the page: $it"); success = false }
                .getOrNull() ?: return
            for (uuid in current.map { it.uuid }.toSet() - snapshotUuids) {
                blockRepository.deleteBlock(uuid, deleteChildren = false)
                    .onLeft { logger.error("restorePageToSnapshot: deleteBlock failed: $it"); success = false }
            }
            if (success) {
                blockRepository.saveBlocks(inSaveOrder(snapshot))
                    .onLeft { logger.error("restorePageToSnapshot: saveBlocks failed: $it"); success = false }
            }
        }
        // Route the delete+save pair through the actor so it doesn't race with queued content saves.
        writeActor?.execute { restore(); Unit.right() } ?: restore()
        if (!success) return
        _blocks.update { state ->
            // Text typed while the write waited stays; its own write is queued behind this one.
            val typedSince = textEdits.value.lastEdit.filterValues { it > mark.ordinal }.mapValues { Long.MAX_VALUE }
            state + (pageUuid to BlockTreeAlgorithms.mergeBlocks(state[pageUuid].orEmpty(), snapshot, typedSince, emptySet()).mergedBlocks)
        }
        queueDiskSave(pageUuid)
    }

    private suspend fun refreshBlocksForPage(blockUuid: BlockUuid) {
        val pageUuid = _blocks.value.entries
            .find { (_, blocks) -> blocks.any { it.uuid == blockUuid } }
            ?.key ?: return

        pullBlocksForPage(PageUuid(pageUuid))

        queueDiskSave(pageUuid)
    }

    override fun indentBlock(blockUuid: BlockUuid): Job = scope.launch {
        val pageUuid = getPageUuidForBlock(blockUuid) ?: return@launch
        inUndoOrder {
            val before = takePageSnapshot(pageUuid)
            writeIndentBlock(blockUuid)
            refreshBlocksForPage(blockUuid)
            val after = takePageSnapshot(pageUuid)
            record(
                undo = { restorePageToSnapshot(pageUuid, before); requestEditBlock(blockUuid) },
                redo = { restorePageToSnapshot(pageUuid, after); requestEditBlock(blockUuid) }
            )
        }
    }

    override fun outdentBlock(blockUuid: BlockUuid): Job = scope.launch {
        val pageUuid = getPageUuidForBlock(blockUuid) ?: return@launch
        inUndoOrder {
            val before = takePageSnapshot(pageUuid)
            writeOutdentBlock(blockUuid).onLeft { err -> logger.error("outdentBlock: DB write failed for $blockUuid: $err") }
            refreshBlocksForPage(blockUuid)
            val after = takePageSnapshot(pageUuid)
            record(
                undo = { restorePageToSnapshot(pageUuid, before); requestEditBlock(blockUuid) },
                redo = { restorePageToSnapshot(pageUuid, after); requestEditBlock(blockUuid) }
            )
        }
    }

    override fun moveBlockUp(blockUuid: BlockUuid): Job = scope.launch {
        val pageUuid = getPageUuidForBlock(blockUuid) ?: return@launch
        val before = takePageSnapshot(pageUuid)
        if (before.siblingsOf(blockUuid).firstOrNull()?.uuid == blockUuid) {
            _moveNotices.tryEmit(NO_SIBLING_TO_MOVE_PAST)
            return@launch
        }
        inUndoOrder {
            writeMoveBlockUp(blockUuid)
            refreshBlocksForPage(blockUuid)
            val after = takePageSnapshot(pageUuid)
            record(
                undo = { restorePageToSnapshot(pageUuid, before); requestEditBlock(blockUuid) },
                redo = { restorePageToSnapshot(pageUuid, after); requestEditBlock(blockUuid) }
            )
        }
    }

    override fun moveBlockDown(blockUuid: BlockUuid): Job = scope.launch {
        val pageUuid = getPageUuidForBlock(blockUuid) ?: return@launch
        val before = takePageSnapshot(pageUuid)
        if (before.siblingsOf(blockUuid).lastOrNull()?.uuid == blockUuid) {
            _moveNotices.tryEmit(NO_SIBLING_TO_MOVE_PAST)
            return@launch
        }
        inUndoOrder {
            writeMoveBlockDown(blockUuid)
            refreshBlocksForPage(blockUuid)
            val after = takePageSnapshot(pageUuid)
            record(
                undo = { restorePageToSnapshot(pageUuid, before); requestEditBlock(blockUuid) },
                redo = { restorePageToSnapshot(pageUuid, after); requestEditBlock(blockUuid) }
            )
        }
    }

    /** Puts [new] after the line at [index], the next sibling now to its right, as the database is about to have them. */
    private fun MutableList<Block>.insertAfter(index: Int, new: Block) {
        val source = this[index]
        val next = indexOfFirst { it.leftUuid == source.uuid && it.parentUuid == source.parentUuid }
        if (next >= 0) this[next] = this[next].copy(leftUuid = new.uuid)
        add(index + 1, new)
    }

    /** The reverse of [insertAfter], for a line the database refused. */
    private fun MutableList<Block>.takeBack(new: Block) {
        removeAll { it.uuid == new.uuid }
        val next = indexOfFirst { it.leftUuid == new.uuid }
        if (next >= 0) this[next] = this[next].copy(leftUuid = new.leftUuid)
    }

    private fun nextSiblingPositionFor(block: Block, pageUuidStr: String): String? =
        _blocks.value[pageUuidStr]
            ?.filter { it.parentUuid == block.parentUuid }
            ?.sortedBy { it.position }
            ?.firstOrNull { it.position > block.position }
            ?.position

    override fun addNewBlock(currentBlockUuid: BlockUuid): Job = scope.launch {
        // Held for the whole split (read-through-write) so a concurrent link/text insertion on
        // currentBlockUuid can't land between the content read here and writeSplitBlock below —
        // otherwise cursorPosition is computed against stale content length and the split point
        // lands mid-insertion. Mirrors insertTextAtCursor/insertLinkAtCursor/etc.
        contentMutationMutex(currentBlockUuid).withLock {
        val sourceBlock = findBlockOrNull(currentBlockUuid) ?: return@launch
        val pageUuidStr = sourceBlock.pageUuid.value
        val before = takePageSnapshot(pageUuidStr)
        val cursorPosition = sourceBlock.content.length

        // Optimistic: insert empty new block in-memory and move focus immediately
        val expectedNewUuid = UuidGenerator.generateV7()
        val expectedNewBlockUuid = BlockUuid(expectedNewUuid)
        val now = kotlin.time.Clock.System.now()
        val optimisticPosition = FractionalIndexing.generateKeyBetween(sourceBlock.position, nextSiblingPositionFor(sourceBlock, pageUuidStr))
        val optimisticNew = sourceBlock.copy(
            uuid = expectedNewBlockUuid,
            content = "",
            position = optimisticPosition,
            leftUuid = currentBlockUuid,
            createdAt = now,
            updatedAt = now,
        )
        pendingNewBlockUuids.update { it + expectedNewUuid }
        _blocks.update { state ->
            val pageBlocks = state[pageUuidStr]?.toMutableList() ?: return@update state
            val idx = pageBlocks.indexOfFirst { it.uuid == currentBlockUuid }
            if (idx >= 0) pageBlocks.insertAfter(idx, optimisticNew)
            state + (pageUuidStr to pageBlocks)
        }
        requestEditBlock(expectedNewBlockUuid)   // focus moves here, before DB

        inUndoOrder {
            writeSplitBlock(currentBlockUuid, cursorPosition, expectedNewBlockUuid).onRight { newBlock ->
                pendingNewBlockUuids.update { it - expectedNewUuid }
                // Repository was given expectedNewUuid — UUIDs always match; no correction needed.
                queueDiskSave(pageUuidStr)
                val after = takePageSnapshot(pageUuidStr)
                record(
                    undo = { restorePageToSnapshot(pageUuidStr, before); requestEditBlock(currentBlockUuid) },
                    redo = { restorePageToSnapshot(pageUuidStr, after); requestEditBlock(newBlock.uuid) }
                )
            }.onLeft { err ->
                logger.error("addNewBlock: DB write failed for $currentBlockUuid: $err")
                pendingNewBlockUuids.update { it - expectedNewUuid }
                // Roll back optimistic update
                _blocks.update { state ->
                    val pageBlocks = state[pageUuidStr]?.toMutableList() ?: return@update state
                    pageBlocks.takeBack(optimisticNew)
                    state + (pageUuidStr to pageBlocks)
                }
                requestEditBlock(currentBlockUuid, cursorPosition)
            }
        }
        }
    }

    override fun splitBlock(blockUuid: BlockUuid, cursorPosition: Int): Job = scope.launch {
        // See addNewBlock: held for the whole split so a concurrent link/text insertion on
        // blockUuid can't land between the content read here and writeSplitBlock below.
        contentMutationMutex(blockUuid).withLock {
        val pageUuid = getPageUuidForBlock(blockUuid) ?: return@launch
        val before = takePageSnapshot(pageUuid)

        // Optimistic: split _blocks in-memory and move focus immediately, re-read via
        // findBlockOrNull (not a bare _blocks lookup) so we see the latest optimistic content
        // even if a concurrent insert just landed while we were waiting for the lock above.
        val sourceBlock = findBlockOrNull(blockUuid) ?: return@launch
        val clampedCursor = cursorPosition.coerceIn(0, sourceBlock.content.length)
        val firstPart = sourceBlock.content.substring(0, clampedCursor).trim()
        val secondPart = sourceBlock.content.substring(clampedCursor).trim()
        val expectedNewUuid = UuidGenerator.generateV7()
        val expectedNewBlockUuid = BlockUuid(expectedNewUuid)
        val now = kotlin.time.Clock.System.now()
        val optimisticSplitPosition = FractionalIndexing.generateKeyBetween(sourceBlock.position, nextSiblingPositionFor(sourceBlock, pageUuid))
        // Until the write returns, a refresh that read the database before it must not bring the whole line back.
        noteTextEdit(blockUuid.value)
        val optimisticNew = sourceBlock.copy(
            uuid = expectedNewBlockUuid,
            content = secondPart,
            position = optimisticSplitPosition,
            leftUuid = blockUuid,
            createdAt = now,
            updatedAt = now,
        )
        pendingNewBlockUuids.update { it + expectedNewUuid }
        _blocks.update { state ->
            val pageBlocks = state[pageUuid]?.toMutableList() ?: return@update state
            val idx = pageBlocks.indexOfFirst { it.uuid == blockUuid }
            if (idx >= 0) {
                pageBlocks[idx] = pageBlocks[idx].copy(content = firstPart)
                pageBlocks.insertAfter(idx, optimisticNew)
            }
            state + (pageUuid to pageBlocks)
        }
        requestEditBlock(expectedNewBlockUuid)   // focus moves here, before DB

        inUndoOrder {
            val result = try {
                writeSplitBlock(blockUuid, clampedCursor, expectedNewBlockUuid)
            } finally {
                noteTextWritten(blockUuid.value)
            }
            result.onRight { newBlock ->
                pendingNewBlockUuids.update { it - expectedNewUuid }
                // Repository was given expectedNewUuid — UUIDs always match; no correction needed.
                queueDiskSave(pageUuid)
                val after = takePageSnapshot(pageUuid)
                record(
                    undo = { restorePageToSnapshot(pageUuid, before); requestEditBlock(blockUuid, clampedCursor) },
                    redo = { restorePageToSnapshot(pageUuid, after); requestEditBlock(newBlock.uuid) }
                )
            }.onLeft { err ->
                logger.error("splitBlock: DB write failed for $blockUuid: $err")
                pendingNewBlockUuids.update { it - expectedNewUuid }
                // Roll back optimistic update
                _blocks.update { state ->
                    val pageBlocks = state[pageUuid]?.toMutableList() ?: return@update state
                    pageBlocks.takeBack(optimisticNew)
                    val idx = pageBlocks.indexOfFirst { it.uuid == blockUuid }
                    if (idx >= 0) pageBlocks[idx] = pageBlocks[idx].copy(content = sourceBlock.content)
                    state + (pageUuid to pageBlocks)
                }
                requestEditBlock(blockUuid, clampedCursor)
            }
        }
        }
    }

    override fun addBlockToPage(pageUuid: PageUuid): Job = scope.launch {
        val pageUuidStr = pageUuid.value
        // Use in-memory state — avoids a DB round-trip since the page is already observed.
        val blocks = blocksForPage(pageUuidStr)

        val topLevelBlocks = blocks.filter { it.parentUuid == null }.sortedBy { it.position }
        val lastBlock = topLevelBlocks.lastOrNull()
        val newPosition = dev.stapler.stelekit.util.FractionalIndexing.generateKeyBetween(lastBlock?.position, null)

        val now = kotlin.time.Clock.System.now()
        val newBlock = Block(
            uuid = BlockUuid(UuidGenerator.generateV7()),
            pageUuid = pageUuid,
            parentUuid = null,
            leftUuid = lastBlock?.uuid,
            content = "",
            level = 0,
            position = newPosition,
            createdAt = now,
            updatedAt = now,
            properties = emptyMap(),
            isLoaded = true
        )
        // Optimistically add to local state so focus and keyboard land before the DB write
        // completes (the write may be queued behind a Phase-3 batch transaction).
        pendingNewBlockUuids.update { it + newBlock.uuid.value }
        _blocks.update { current ->
            val updated = current.toMutableMap()
            val pageBlocks = updated[pageUuidStr]?.toMutableList() ?: mutableListOf()
            pageBlocks.add(newBlock)
            updated[pageUuidStr] = pageBlocks
            updated
        }
        requestEditBlock(newBlock.uuid)
        writeBlock(newBlock).onLeft { err ->
            logger.error("addBlockToPage: DB write failed for ${newBlock.uuid}: $err")
            // Roll back the optimistic update only if the block content is unchanged. Comparing
            // content rather than checking dirtyBlocks avoids a race where the user types between
            // the dirtyBlocks.containsKey check and the _blocks.update: if the content has already
            // changed, the user's edits are preserved and the next debounce will retry the write.
            _blocks.update { current ->
                val liveContent = current[pageUuidStr]?.find { it.uuid == newBlock.uuid }?.content
                if (liveContent == newBlock.content) {
                    val updated = current.toMutableMap()
                    updated[pageUuidStr] = (updated[pageUuidStr] ?: emptyList()).filter { it.uuid != newBlock.uuid }
                    updated
                } else {
                    current
                }
            }
        }
        pendingNewBlockUuids.update { it - newBlock.uuid.value }
        queueDiskSave(pageUuidStr)
    }

    /**
     * Adds a new block at the end of the page with the given initial [content].
     *
     * Unlike [addBlockToPage] (which starts with empty content and focuses the new block),
     * this variant writes the content immediately without requesting edit focus.
     * Intended for programmatic insertion such as drag-and-drop image attachment.
     */
    fun addBlockWithContent(pageUuid: PageUuid, content: String): Job = scope.launch {
        val pageUuidStr = pageUuid.value
        val blocks = blocksForPage(pageUuidStr)
        val topLevelBlocks = blocks.filter { it.parentUuid == null }.sortedBy { it.position }
        val lastBlock = topLevelBlocks.lastOrNull()
        val newPosition = dev.stapler.stelekit.util.FractionalIndexing.generateKeyBetween(lastBlock?.position, null)

        val now = kotlin.time.Clock.System.now()
        val newBlock = Block(
            uuid = BlockUuid(UuidGenerator.generateV7()),
            pageUuid = pageUuid,
            parentUuid = null,
            leftUuid = lastBlock?.uuid,
            content = content,
            level = 0,
            position = newPosition,
            createdAt = now,
            updatedAt = now,
            properties = emptyMap(),
            isLoaded = true
        )
        _blocks.update { current ->
            val updated = current.toMutableMap()
            val pageBlocks = updated[pageUuidStr]?.toMutableList() ?: mutableListOf()
            pageBlocks.add(newBlock)
            updated[pageUuidStr] = pageBlocks
            updated
        }
        writeBlock(newBlock).onLeft { err ->
            logger.error("addBlockWithContent: DB write failed for ${newBlock.uuid}: $err")
            _blocks.update { current ->
                val liveContent = current[pageUuidStr]?.find { it.uuid == newBlock.uuid }?.content
                if (liveContent == newBlock.content) {
                    val updated = current.toMutableMap()
                    updated[pageUuidStr] = (updated[pageUuidStr] ?: emptyList()).filter { it.uuid != newBlock.uuid }
                    updated
                } else {
                    current
                }
            }
        }
        queueDiskSave(pageUuidStr)
    }

    /**
     * Joins [from] onto the end of [into], cursor at the seam. In memory first, like the database is about to: whatever is
     * typed next must land in the joined text, or its write would put back a line that lacks [from].
     */
    private suspend fun joinBlocks(into: Block, from: Block, before: List<Block>) {
        val pageUuidStr = into.pageUuid.value
        val editedBefore = _editingBlockUuid.value
        val cursorBefore = _editingCursorIndex.value
        val seam = into.content.length

        val lastChild = before.filter { it.parentUuid == into.uuid && it.uuid != from.uuid }.maxByOrNull { it.position }
        var lastPosition = lastChild?.position
        var left = lastChild?.uuid ?: into.uuid
        val moved = before.filter { it.parentUuid == from.uuid }.sortedBy { it.position }.associate { child ->
            val position = FractionalIndexing.generateKeyBetween(lastPosition, null)
            val place = child.copy(parentUuid = into.uuid, position = position, leftUuid = left, level = into.level + 1)
            lastPosition = position
            left = child.uuid
            child.uuid to place
        }
        // Until the write returns, a refresh that read the database before it must bring back neither text.
        noteTextEdit(into.uuid.value)
        noteTextEdit(from.uuid.value)
        textEdits.update { it.copy(joinedAway = it.joinedAway + (from.uuid.value to pageUuidStr)) }
        _blocks.update { state ->
            val page = state[pageUuidStr] ?: return@update state
            state + (pageUuidStr to page.mapNotNull { block ->
                val place = moved[block.uuid]
                when {
                    block.uuid == from.uuid -> null
                    block.uuid == into.uuid -> block.copy(content = into.content + from.content)
                    place != null -> block.inPlaceOf(place)
                    block.leftUuid == from.uuid -> block.copy(leftUuid = from.leftUuid)
                    else -> block
                }
            })
        }
        requestEditBlock(into.uuid, seam)

        inUndoOrder {
            val result = try {
                writeMergeBlocks(into.uuid, from.uuid, "", into.pageUuid)
            } finally {
                noteTextWritten(into.uuid.value)
                noteTextWritten(from.uuid.value)
            }
            result.onRight {
                queueDiskSave(pageUuidStr)
                val after = takePageSnapshot(pageUuidStr)
                record(
                    undo = { restorePageToSnapshot(pageUuidStr, before); requestEditBlock(from.uuid, 0) },
                    redo = { restorePageToSnapshot(pageUuidStr, after); requestEditBlock(into.uuid, seam) }
                )
            }.onLeft { err ->
                logger.error("joinBlocks: DB write failed for ${from.uuid}: $err")
                textEdits.update { it.copy(joinedAway = it.joinedAway - from.uuid.value) }
                _blocks.update { state ->
                    val page = state[pageUuidStr] ?: return@update state
                    val old = before.associateBy { it.uuid }
                    // Whatever was typed since stays, even if that leaves the second line's words in both places.
                    state + (pageUuidStr to page.filter { it.uuid != from.uuid }.map { block ->
                        when {
                            block.uuid == into.uuid && block.content == into.content + from.content -> block.copy(content = into.content)
                            block.uuid in moved || old[block.uuid]?.leftUuid == from.uuid -> block.inPlaceOf(old.getValue(block.uuid))
                            else -> block
                        }
                    } + from)
                }
                // Restore the exact focus state that existed before the optimistic move.
                requestEditBlock(editedBefore, cursorBefore)
            }
        }
    }

    private fun Block.inPlaceOf(other: Block): Block =
        copy(parentUuid = other.parentUuid, position = other.position, leftUuid = other.leftUuid, level = other.level)

    /** The page as the screen shows it, lines still waiting for the database included; from the database when not loaded. */
    private suspend fun currentPage(pageUuid: PageUuid): List<Block> =
        blocksForPage(pageUuid.value).ifEmpty { takePageSnapshot(pageUuid.value) }

    private fun List<Block>.siblingBefore(block: Block): Block? =
        filter { it.parentUuid == block.parentUuid && it.position < block.position }.maxByOrNull { it.position }

    override fun mergeBlock(blockUuid: BlockUuid): Job = scope.launch {
        val currentBlock = findBlockOrNull(blockUuid) ?: return@launch
        val before = currentPage(currentBlock.pageUuid)
        val previous = before.siblingBefore(currentBlock) ?: return@launch
        joinBlocks(into = previous, from = currentBlock, before = before)
    }

    override fun handleBackspace(blockUuid: BlockUuid): Job = scope.launch {
        val currentBlock = findBlockOrNull(blockUuid) ?: return@launch
        val pageUuidStr = currentBlock.pageUuid.value
        val before = currentPage(currentBlock.pageUuid)
        val previous = before.siblingBefore(currentBlock)
        val parent = before.find { it.uuid == currentBlock.parentUuid }

        suspend fun deleteAndFocus(focusUuid: BlockUuid, focusPos: Int) {
            // Move focus before the DB round-trip so keyboard lands immediately
            requestEditBlock(focusUuid, focusPos)
            inUndoOrder {
                writeDeleteBlockStructural(blockUuid, currentBlock.pageUuid).onRight {
                    queueDiskSave(pageUuidStr)
                    val after = takePageSnapshot(pageUuidStr)
                    record(
                        undo = { restorePageToSnapshot(pageUuidStr, before); requestEditBlock(blockUuid, 0) },
                        redo = { restorePageToSnapshot(pageUuidStr, after); requestEditBlock(focusUuid, focusPos) }
                    )
                }.onLeft { err ->
                    logger.error("handleBackspace: DB delete failed for $blockUuid: $err")
                    requestEditBlock(blockUuid, 0)
                }
            }
        }

        when {
            previous != null -> joinBlocks(into = previous, from = currentBlock, before = before)
            parent != null && currentBlock.content.isEmpty() -> deleteAndFocus(parent.uuid, parent.content.length)
            parent != null -> joinBlocks(into = parent, from = currentBlock, before = before)
            currentBlock.parentUuid == null && currentBlock.content.isEmpty() -> {
                val next = before.filter { it.parentUuid == null && it.uuid != blockUuid }.minByOrNull { it.position }
                if (next != null) deleteAndFocus(next.uuid, 0)
            }
        }
    }

    // ---- Focus navigation ----

    override fun focusPreviousBlock(blockUuid: BlockUuid): Job = scope.launch {
        val currentBlock = blockRepository.getBlockByUuid(blockUuid).first().getOrNull() ?: return@launch
        val visibleBlocks = getVisibleBlocksForPage(currentBlock.pageUuid.value)
        val currentIndex = visibleBlocks.indexOfFirst { it.uuid == blockUuid }
        if (currentIndex > 0) {
            val prevBlock = visibleBlocks[currentIndex - 1]
            requestEditBlock(prevBlock.uuid, prevBlock.content.length)
        }
    }

    override fun focusNextBlock(blockUuid: BlockUuid): Job = scope.launch {
        val currentBlock = blockRepository.getBlockByUuid(blockUuid).first().getOrNull() ?: return@launch
        val visibleBlocks = getVisibleBlocksForPage(currentBlock.pageUuid.value)
        val currentIndex = visibleBlocks.indexOfFirst { it.uuid == blockUuid }
        if (currentIndex >= 0 && currentIndex < visibleBlocks.size - 1) {
            val nextBlock = visibleBlocks[currentIndex + 1]
            requestEditBlock(nextBlock.uuid, 0)
        }
    }

    private fun getVisibleBlocksForPage(pageUuid: String): List<Block> {
        val blocks = _blocks.value[pageUuid] ?: return emptyList()
        val collapsedUuids = _collapsedBlockUuids.value
        val sortedBlocks = BlockSorter.sort(blocks)
        if (collapsedUuids.isEmpty()) return sortedBlocks

        val childrenByParent = blocks.groupBy { it.parentUuid?.value }

        fun getDescendantUuids(blockUuid: String): Set<String> {
            val descendants = mutableSetOf<String>()
            val queue = ArrayDeque<String>()
            queue.add(blockUuid)
            while (queue.isNotEmpty()) {
                val current = queue.removeFirst()
                childrenByParent[current]?.forEach { child ->
                    // The add guard doubles as the visited set, so a cycle terminates.
                    if (descendants.add(child.uuid.value)) queue.add(child.uuid.value)
                }
            }
            return descendants
        }

        val hiddenUuids = collapsedUuids.flatMap { getDescendantUuids(it) }.toSet()
        return sortedBlocks.filter { it.uuid.value !in hiddenUuids }
    }

    // ---- Page content loading ----

    private val _loadingPageUuids = MutableStateFlow<Set<String>>(emptySet())
    val loadingPageUuids: StateFlow<Set<String>> = _loadingPageUuids.asStateFlow()

    fun loadPageContent(pageUuid: PageUuid): Job = scope.launch {
        val pageUuidStr = pageUuid.value
        if (_loadingPageUuids.value.contains(pageUuidStr)) return@launch

        _loadingPageUuids.update { it + pageUuidStr }
        try {
            val blocksResult = blockRepository.getBlocksForPage(pageUuid).first()
            val currentBlocks = blocksResult.getOrNull() ?: emptyList()
            val hasUnloadedBlocks = currentBlocks.isNotEmpty() && currentBlocks.any { !it.isLoaded }

            if (hasUnloadedBlocks) {
                graphLoader.loadFullPage(pageUuidStr)
            }

            // Re-fetch and update after potential reload
            pullBlocksForPage(pageUuid)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.error("Failed to load page content: $pageUuidStr", e)
        } finally {
            _loadingPageUuids.update { it - pageUuidStr }
        }
    }

    fun close() {
        scope.cancel()
    }
}

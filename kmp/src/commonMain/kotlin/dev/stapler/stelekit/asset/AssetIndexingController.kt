package dev.stapler.stelekit.asset

import dev.stapler.stelekit.asset.pipeline.AssetBuildFlags
import dev.stapler.stelekit.asset.pipeline.PipelineRunMarker
import dev.stapler.stelekit.db.DatabaseWriteActor
import dev.stapler.stelekit.logging.Logger
import dev.stapler.stelekit.model.EffectiveNotesPath
import dev.stapler.stelekit.platform.FileSystem
import dev.stapler.stelekit.platform.Settings
import dev.stapler.stelekit.service.AttachmentResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Owns the `asset_pipeline_enabled` switch and decides when [AssetIndexService] runs.
 *
 * [isActive] (switch exposed by the build AND stored flag true) gates the plugin stage only. The
 * bounded file walk and attachment registration always run, because the Library lists `asset_index`
 * and a release build, which hides the switch, would otherwise never populate it.
 */
class AssetIndexingController(
    private val settings: Settings,
    private val indexService: AssetIndexService,
    private val toggleVisibleProvider: () -> Boolean = { AssetBuildFlags.PIPELINE_TOGGLE_VISIBLE },
    /** Shared with the plugin drain so one marker covers the whole pipeline. */
    private val runMarker: PipelineRunMarker = PipelineRunMarker(settings),
) {
    private val logger = Logger("AssetIndexingController")

    private companion object {
        const val MARKER_OWNER = "index"
    }

    private class GraphContext(
        val notesPath: EffectiveNotesPath,
        val writeActor: DatabaseWriteActor?,
        val fileSystem: FileSystem,
    )

    private var graph: GraphContext? = null

    // Evaluated before the flag is read: a tripped breaker writes the flag off.
    private val _breakerTripped = MutableStateFlow(runMarker.evaluateAtLaunch())
    private val _enabled = MutableStateFlow(readFlag())

    /** True after repeated unclean exits turned the pipeline off; cleared when the owner re-enables it. */
    val breakerTripped: StateFlow<Boolean> = _breakerTripped.asStateFlow()

    private val markerScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    init {
        // Any state that is not a running walk is a clean stop (finished, skipped for want of an assets/ folder,
        // or a failure the walk caught); ending is a no-op unless this owner began. The flow is conflated, so a
        // fast walk may never show Counting here. A walk that throws is therefore no longer a breaker signal.
        markerScope.launch {
            indexService.progress.collect {
                // Re-read the current value: a stale Idle handled after a new walk began must not end its marker.
                if (!isWalking(it) && !isWalking(indexService.progress.value)) runMarker.end(MARKER_OWNER)
            }
        }
    }

    private fun isWalking(p: AssetIndexProgress) = p is AssetIndexProgress.Counting || p is AssetIndexProgress.Indexing

    private val _registrations = MutableStateFlow(0)

    /** Counts files recorded by [registerAttachment], so the plugin stage can pick them up. */
    val registrations: StateFlow<Int> = _registrations.asStateFlow()

    val toggleVisible: Boolean get() = toggleVisibleProvider()

    /** The stored flag; independent of whether this build lets the owner see it. */
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    val progress: StateFlow<AssetIndexProgress> = indexService.progress

    val isActive: Boolean get() = toggleVisible && _enabled.value

    private fun readFlag(): Boolean = try {
        settings.getBoolean(AssetBuildFlags.PIPELINE_ENABLED_KEY, false)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        false
    }

    /** Persists the flag and starts or stops the backfill immediately, without a restart. */
    fun setEnabled(value: Boolean) {
        if (!toggleVisible) return
        if (value) {
            runMarker.reset()
            _breakerTripped.value = false
        }
        settings.putBoolean(AssetBuildFlags.PIPELINE_ENABLED_KEY, value)
        _enabled.value = value
        reconcile()
    }

    /** The graph finished loading; start indexing if the switch is on. */
    fun onGraphReady(notesPath: EffectiveNotesPath, writeActor: DatabaseWriteActor?, fileSystem: FileSystem) {
        graph = GraphContext(notesPath, writeActor, fileSystem)
        reconcile()
    }

    /**
     * Walks `assets/` again, for files that arrived without an attach (git pull, folder sync).
     * Does nothing before the graph is ready or while a walk is running.
     */
    fun rescan() {
        val running = progress.value.let { it is AssetIndexProgress.Counting || it is AssetIndexProgress.Indexing }
        if (graph != null && !running) reconcile()
    }

    /** The graph is (re)loading or closing; `loadGraph` must never overlap the backfill. */
    fun onGraphNotReady() {
        graph = null
        stopIndexing()
    }

    /**
     * The OS reported memory pressure: drop the running backfill so its buffers can be reclaimed.
     * It restarts on the next graph-ready or switch flip, not automatically.
     */
    fun onMemoryPressure() {
        stopIndexing()
    }

    fun close() {
        graph = null
        runMarker.end(MARKER_OWNER)
        markerScope.cancel()
        indexService.close()
    }

    private fun stopIndexing() {
        indexService.stopBackfill()
        runMarker.end(MARKER_OWNER)
    }

    // The file walk fills asset_index, the Library's only source, so it runs whenever a graph is ready;
    // only the heavier plugin stage stays behind [isActive].
    private fun reconcile() {
        val ctx = graph
        if (ctx == null) {
            stopIndexing()
            return
        }
        if (_breakerTripped.value) {
            // Repeated unclean exits: stop walking; the Library falls back to annotation rows.
            logger.warn("Asset walk skipped: crash-loop breaker is tripped")
            stopIndexing()
            return
        }
        runMarker.begin(MARKER_OWNER)
        indexService.startBackfill(ctx.notesPath, ctx.writeActor, ctx.fileSystem)
    }

    /**
     * Records a file the attach flow just copied into `assets/`. A failure here is logged and
     * swallowed: indexing must never fail an attach.
     */
    suspend fun registerAttachment(result: AttachmentResult) {
        val ctx = graph ?: return
        try {
            val absolute = ctx.notesPath.child(result.relativePath.removePrefix("../"))
            indexService.registerAsset(
                filePath = absolute,
                notesPath = ctx.notesPath,
                writeActor = ctx.writeActor,
                fileSystem = ctx.fileSystem,
            ).fold({ logger.warn("Indexing attachment failed: ${it.message}") }, { _registrations.update { n -> n + 1 } })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logger.warn("Indexing attachment failed: ${e.message}")
        }
    }
}

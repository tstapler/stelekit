// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.capture

import dev.stapler.stelekit.capture.CaptureDelivery.Refused
import dev.stapler.stelekit.capture.CaptureDelivery.Waiting
import dev.stapler.stelekit.capture.CaptureDelivery.Written
import dev.stapler.stelekit.db.GraphManager
import dev.stapler.stelekit.model.GraphId
import dev.stapler.stelekit.platform.FileSystem
import java.nio.file.Path

/**
 * Writes captures that another program handed over: a CLI capture or a page saved from the browser, arriving on
 * the socket ([CaptureSocketListener]) or as a file ([PendingCapturePoller]).
 *
 * They go to the graph chosen in Settings for captures, else the open one. Nothing is queued here: the sender, or the
 * pending file, keeps a capture until the answer is [Written].
 */
class ExternalCaptureWriter(
    private val fileSystem: FileSystem,
    private val hooks: ActiveWriteHooks,
    folder: String = PendingCapturesDirectory.path(),
) {
    private val lock = CaptureLock(Path.of(folder))

    @Volatile
    private var graphManager: GraphManager? = null

    @Volatile
    private var closedGraphs: OffGraphContentRoute? = null

    @Volatile
    private var targetSettings: CaptureTargetSettings? = null

    val isReady: Boolean get() = graphManager != null

    fun attachGraphManager(gm: GraphManager) {
        graphManager = gm
    }

    fun attachClosedGraphRoute(route: OffGraphContentRoute) {
        closedGraphs = route
    }

    fun attachTargetSettings(settings: CaptureTargetSettings) {
        targetSettings = settings
    }

    suspend fun write(pending: PendingCaptureFile): CaptureDelivery =
        exclusively { deliver(pending) } ?: Waiting(WaitReason.NOT_READY)

    /** Runs [block] while no other capture is written, also by another running copy of the app; null if one is at it. */
    internal suspend fun <T> exclusively(block: suspend () -> T): T? = lock.withLock(block)

    /** Call it inside [exclusively]. */
    internal suspend fun deliver(pending: PendingCaptureFile): CaptureDelivery {
        val gm = graphManager ?: return Waiting(WaitReason.NOT_READY)
        val graphs = gm.graphRegistry.value.graphs
        if (graphs.isEmpty()) return Refused(RefuseReason.NO_GRAPH)
        val target = resolveTarget(graphs.map { it.id }.toSet()) ?: gm.getActiveGraphId()
        val info = graphs.firstOrNull { it.id == target } ?: return Waiting(WaitReason.NOT_READY)
        val name = info.displayName.takeIf { graphs.size > 1 }

        val result = when {
            info.isParanoidMode -> Refused(RefuseReason.ENCRYPTED_GRAPH)
            // Writing would create an empty graph where an unplugged or unmounted drive belongs.
            !fileSystem.directoryExists(info.effectiveNotesPath.value) -> Waiting(WaitReason.FOLDER_UNAVAILABLE)
            info.id == gm.getActiveGraphId() -> OpenGraphCaptureWriter(gm, hooks).write(info.id, pending.text, pending.captureId)
            else -> writeClosedGraph(info.id, pending)
        }
        return when (result) {
            is Written -> result.copy(graph = name)
            is Waiting -> result.copy(graph = name)
            is Refused -> result.copy(graph = name)
        }
    }

    private suspend fun writeClosedGraph(graphId: GraphId, pending: PendingCaptureFile): CaptureDelivery {
        val route = closedGraphs ?: return Waiting(WaitReason.NOT_READY)
        return when (val outcome = route.append(graphId, pending.text, pending.captureId)) {
            is AppendOutcome.Appended, is AppendOutcome.AppendedOffGraph, AppendOutcome.AlreadyPresent -> Written()
            is AppendOutcome.Deferred -> Waiting(
                when {
                    outcome.permanent -> WaitReason.NEEDS_OPEN_GRAPH
                    outcome.reason == OffGraphCapture.REASON_TARGET_BUSY -> WaitReason.NOT_READY
                    outcome.reason == OffGraphCapture.REASON_WRITE_FAILED -> WaitReason.WRITE_FAILED
                    else -> WaitReason.FOLDER_UNAVAILABLE
                },
            )
            is AppendOutcome.Queued, is AppendOutcome.Failed -> Waiting(WaitReason.WRITE_FAILED)
        }
    }

    private fun resolveTarget(graphs: Set<GraphId>): GraphId? {
        val settings = targetSettings ?: return null
        return (CaptureTargetResolver.resolve(settings, graphs) as? CaptureTarget.NamedGraph)?.graphId
    }
}

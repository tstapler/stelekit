// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.capture

import dev.stapler.stelekit.db.GraphManager
import dev.stapler.stelekit.platform.PlatformFileSystem
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Writes captures that another process handed over: a CLI capture or a page saved from the browser, arriving on
 * the socket ([CaptureSocketListener]) or as a file ([PendingCapturePoller]).
 *
 * They land where the popup's captures land: the graph chosen in Settings for captures, else the open one. Both
 * sources share one instance in the app, because a write reads the journal and then saves it whole: a file replay
 * running beside a socket write would otherwise drop one of the two from the page.
 */
class ExternalCaptureWriter(private val fileSystem: PlatformFileSystem) {

    @Volatile
    private var graphManager: GraphManager? = null

    @Volatile
    private var appender: JournalAppender? = null

    @Volatile
    private var targetSettings: CaptureTargetSettings? = null

    private val writes = Mutex()

    val isReady: Boolean get() = graphManager != null

    fun attachGraphManager(gm: GraphManager) {
        graphManager = gm
    }

    /** The share pipeline's appender, which can also write to graphs that are not open. */
    fun attachAppender(journalAppender: JournalAppender) {
        appender = journalAppender
    }

    fun attachTargetSettings(settings: CaptureTargetSettings) {
        targetSettings = settings
    }

    suspend fun write(pending: PendingCaptureFile): AppendOutcome = writes.withLock {
        val gm = graphManager ?: return AppendOutcome.Failed("No graph manager yet", CaptureResult.NoActiveGraph)
        val target = resolveTarget(gm)
        // The vault-lock gate only concerns the open graph; an off-graph write has its own checks.
        val writesOpenGraph = target !is CaptureTarget.NamedGraph || target.graphId == gm.getActiveGraphId()
        val blocked = if (writesOpenGraph) CaptureWriter.resolveCaptureAvailability(gm) else null
        if (blocked != null) return AppendOutcome.Failed("unavailable", blocked)
        (appender ?: JournalAppender(gm, fileSystem)).append(target, pending.text, pending.captureId)
    }

    private fun resolveTarget(gm: GraphManager): CaptureTarget {
        val settings = targetSettings ?: return CaptureTarget.ActiveGraph
        return CaptureTargetResolver.resolve(settings, gm.graphRegistry.value.graphs.map { it.id }.toSet())
    }
}

/** The capture is in the notes or in the app's own durable queue, so the sender may forget it. */
val AppendOutcome.isSafe: Boolean
    get() = when (this) {
        is AppendOutcome.Appended, is AppendOutcome.AppendedOffGraph, AppendOutcome.AlreadyPresent, is AppendOutcome.Queued -> true
        is AppendOutcome.Deferred, is AppendOutcome.Failed -> false
    }

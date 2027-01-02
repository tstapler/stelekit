// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.capture

import kotlin.time.ComparableTimeMark
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeSource

/**
 * Tells the user in the app that a capture made earlier still isn't in the notes. Whoever made it was
 * told that it is queued, so silence here would be a promise that nobody keeps.
 *
 * Each reason is told once, as long as it lasts. One that needs the user is shown at once; one that usually passes by
 * itself only after [PATIENCE].
 */
internal class HeldCaptureNotices(
    private val timeSource: TimeSource.WithComparableMarks = TimeSource.Monotonic,
    private val show: (String) -> Unit,
) {
    private class Reason(var since: ComparableTimeMark?, var lastSeen: ComparableTimeMark, var told: Boolean = false)

    private val reasons = mutableMapOf<CaptureDelivery, Reason>()

    /** [held] is why captures wait right now, one entry per reason and graph. */
    fun update(held: Set<CaptureDelivery>) {
        val now = timeSource.markNow()
        // What comes back after it was gone for a while is news again; what comes and goes is not.
        reasons.entries.removeAll { (delivery, reason) -> delivery !in held && now - reason.lastSeen >= PATIENCE }
        for ((delivery, reason) in reasons) if (delivery !in held) reason.since = null
        for (delivery in held) {
            val reason = reasons.getOrPut(delivery) { Reason(now, now) }
            reason.lastSeen = now
            val since = reason.since ?: now.also { reason.since = it }
            val due = delivery is CaptureDelivery.Refused || now - since >= PATIENCE
            if (!due || reason.told) continue
            reason.told = true
            text(delivery)?.let(show)
        }
    }

    companion object {
        val PATIENCE = 5.minutes

        internal fun text(delivery: CaptureDelivery): String? {
            val graph = delivery.graph
            return when (delivery) {
                is CaptureDelivery.Written -> null
                is CaptureDelivery.Refused -> when (delivery.reason) {
                    RefuseReason.ENCRYPTED_GRAPH -> "A capture is waiting: " + if (graph != null) {
                        "$graph is encrypted. Choose another Default capture graph in Settings."
                    } else {
                        "your graph is encrypted. Add another one and make it the Default capture graph in Settings."
                    }
                    RefuseReason.NO_GRAPH -> "A capture is waiting. Open or add a graph to keep it in."
                }
                is CaptureDelivery.Waiting -> when (delivery.reason) {
                    WaitReason.NOT_RUNNING, WaitReason.NOT_READY -> null
                    WaitReason.PAGE_BUSY -> 
                        "A capture is waiting: its journal has changes that aren't saved yet. Open that journal and finish the edit."
                    WaitReason.UNREAD_DISK_CHANGE ->
                        "A capture is waiting: its journal was changed outside SteleKit. Open that journal to load the change."
                    WaitReason.NEEDS_OPEN_GRAPH -> "A capture is waiting for ${graph ?: "another graph"}. Open that graph to add it."
                    WaitReason.FOLDER_UNAVAILABLE ->
                        "A capture is waiting: SteleKit can't write to the folder of ${graph ?: "your graph"}. " +
                            "Check that its drive is connected and that the folder isn't read-only."
                    WaitReason.WRITE_FAILED ->
                        "A capture is waiting: SteleKit couldn't save the journal. Check that the disk isn't full."
                }
            }
        }
    }
}

// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.capture

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

class HeldCaptureNoticesTest {
    private val time = TestTimeSource()
    private val shown = mutableListOf<String>()
    private val notices = HeldCaptureNotices(time) { shown += it }

    private val encrypted = CaptureDelivery.Refused(RefuseReason.ENCRYPTED_GRAPH)
    private val unread = CaptureDelivery.Waiting(WaitReason.UNREAD_DISK_CHANGE)

    @Test
    fun what_needs_the_user_is_shown_at_once_and_once() {
        repeat(3) { notices.update(setOf(encrypted)) }
        notices.update(emptySet())
        notices.update(setOf(encrypted))
        assertEquals(
            listOf("A capture is waiting: your graph is encrypted. Add another one and make it the Default capture graph in Settings."), shown,
        )
    }

    @Test
    fun what_comes_back_later_is_told_again() {
        notices.update(setOf(encrypted))
        notices.update(emptySet())
        time += HeldCaptureNotices.PATIENCE
        notices.update(emptySet())
        notices.update(setOf(encrypted))
        assertEquals(2, shown.size)
    }

    @Test
    fun what_usually_passes_is_shown_only_if_it_lasts() {
        notices.update(setOf(unread))
        time += 4.minutes
        notices.update(emptySet()) // It passed, and the clock starts again the next time.
        notices.update(setOf(unread))
        time += 4.minutes
        notices.update(setOf(unread))
        assertEquals(emptyList(), shown)
        time += 1.minutes + 1.seconds
        notices.update(setOf(unread))
        assertEquals(1, shown.size)
    }

    @Test
    fun a_graph_that_is_opening_is_no_news_and_every_other_reason_has_words() {
        for (reason in WaitReason.entries) {
            val text = HeldCaptureNotices.text(CaptureDelivery.Waiting(reason, "Work"))
            val quiet = reason == WaitReason.NOT_RUNNING || reason == WaitReason.NOT_READY
            assertEquals(quiet, text == null, "$reason")
        }
        val named = HeldCaptureNotices.text(CaptureDelivery.Refused(RefuseReason.ENCRYPTED_GRAPH, "Work"))
        assertEquals("A capture is waiting: Work is encrypted. Choose another Default capture graph in Settings.", named)
        for (reason in RefuseReason.entries) assertTrue(HeldCaptureNotices.text(CaptureDelivery.Refused(reason)) != null)
    }
}

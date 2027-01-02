// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.capture

import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import org.junit.Rule

/**
 * The answer on the socket can get lost after the app wrote the capture. The sender then leaves the same capture as a
 * file, and adding that must not put it in the journal a second time, also when the journal was read anew in between.
 */
class CaptureDeliveryDedupIntegrationTest {

    @get:Rule
    val graphs = OpenGraphs()

    @Test
    fun captureDelivery_should_KeepOneBullet_When_TheAnswerIsLostAndTheFileFollows() = runBlocking<Unit> {
        val graph = graphs.open(OpenGraphFixture.today("- one\n"))
        val pending = capture("Ship the feature before the answer times out")
        val folder = OpenGraphFixture.newFolder("capture-dedup")
        val captures = graph.captures()
        assertEquals(CaptureDelivery.Written(), captures.write(pending))

        val file = PendingCaptureWriter.write(pending, folder.toString())
        graph.changeOutside(graph.journalFile(), graph.journal() + "- two\n")
        graph.readOutsideChange(graph.journalFile())
        PendingCapturePoller(captures, folder.toString()).scanOnce()

        assertFalse(Files.exists(file))
        assertEquals(listOf("one", pending.text, "two"), graph.journalLines())
    }
}

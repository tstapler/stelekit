// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.capture

import dev.stapler.stelekit.util.UuidGenerator
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.time.LocalDate
import kotlin.io.path.listDirectoryEntries
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.Rule

/** The real poll loop ([PendingCapturePoller.start]) against a real database, files and folder. */
class PendingCapturePollerIntegrationTest {

    @get:Rule
    val graphs = OpenGraphs()

    @Test
    fun pendingCapturePoller_should_DrainItsFolderInOrder_When_Started() = runBlocking<Unit> {
        val graph = graphs.open()
        val folder = OpenGraphFixture.newFolder("pending-captures-integration")
        val texts = listOf("Buy milk", "Call the dentist", "Ship the feature")
        // Ids made in the same millisecond have no order.
        for ((i, text) in texts.withIndex()) {
            PendingCaptureWriter.write(capture(text, UuidGenerator.generateV7().replaceRange(0, 13, "0193abcd-000$i")), folder.toString())
        }

        val poller = PendingCapturePoller(graph.captures(), folder.toString(), pollIntervalMs = 200L)
        try {
            poller.start()
            withTimeout(10_000) {
                while (folder.listDirectoryEntries("*.json").isNotEmpty()) delay(50)
            }
            assertEquals(texts, graph.journalLines(LocalDate.parse("2024-12-09")))
        } finally {
            poller.stop()
        }
    }
}

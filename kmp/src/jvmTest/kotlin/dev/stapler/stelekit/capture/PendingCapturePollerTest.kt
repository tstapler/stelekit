// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.capture

import dev.stapler.stelekit.repository.GraphBackend
import dev.stapler.stelekit.logging.LogEntry
import dev.stapler.stelekit.logging.LogManager
import dev.stapler.stelekit.logging.LogSink
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.io.path.exists
import kotlin.io.path.name
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Rule

/** Files that other programs left for the app: each is added once, stays until it is, and blocks no other. */
class PendingCapturePollerTest {

    @get:Rule
    val graphs = OpenGraphs()

    private val folder = OpenGraphFixture.newFolder("pending-captures")
    private val scans = mutableListOf<Set<CaptureDelivery>>()

    private suspend fun openGraph() = graphs.open(backend = GraphBackend.IN_MEMORY)

    private fun leave(text: String): Path = PendingCaptureWriter.write(capture(text), folder.toString())

    private fun poller(captures: ExternalCaptureWriter) = PendingCapturePoller(captures, folder.toString(), onScanned = { scans += it })

    private fun OpenGraphFixture.poller(settings: CaptureTargetSettings? = null) = poller(captures(settings))

    @Test
    fun a_waiting_file_is_added_and_deleted() = runBlocking<Unit> {
        val graph = openGraph()
        val file = leave("Buy milk")

        graph.poller().scanOnce()

        assertFalse(file.exists())
        assertEquals(listOf("Buy milk"), graph.journalLines())
        assertEquals(emptySet(), scans.single())
    }

    @Test
    fun before_the_app_is_ready_files_stay() = runBlocking<Unit> {
        val file = leave("Buy milk")
        val notReady = ExternalCaptureWriter(dev.stapler.stelekit.platform.PlatformFileSystem(), ActiveWriteHooks(), folder.toString())
        poller(notReady).scanOnce()
        assertTrue(file.exists())
    }

    @Test
    fun a_file_that_is_no_capture_is_set_aside_and_blocks_nothing() = runBlocking<Unit> {
        val graph = openGraph()
        val broken = listOf("""{ this is not json""", """{"captureId":"../../x","text":"t","capturedAt":""}""").mapIndexed { i, json ->
            folder.resolve("0$i.json").also { Files.writeString(it, json) }
        }
        leave("Buy milk")

        graph.poller().scanOnce()

        for (file in broken) {
            assertFalse(file.exists())
            assertTrue(file.resolveSibling("${file.name}.failed").exists())
        }
        assertEquals(listOf("Buy milk"), graph.journalLines())
    }

    @Test
    fun files_from_other_versions_are_read() = runBlocking<Unit> {
        val graph = openGraph()
        val pending = capture("from a newer one")
        val newer = pending.encode().replaceFirst("{", """{"source":"browser","tags":["x"],""")
        Files.writeString(folder.resolve("${pending.captureId}.json"), newer)
        graph.poller().scanOnce()
        assertEquals(listOf("from a newer one"), graph.journalLines())
    }

    @Test
    fun a_held_file_stays_is_logged_once_and_is_added_when_the_reason_is_gone() = runBlocking<Unit> {
        val graph = openGraph()
        graph.hooks.binding.value?.let(graph.hooks::unregister)
        val file = leave("a private thought")
        val poller = graph.poller()

        val lines = logged { repeat(100) { poller.scanOnce() } }

        assertTrue(file.exists())
        assertEquals(1, lines.count { file.name in it }, lines.joinToString("\n"))
        assertTrue(lines.none { "private" in it })
        assertEquals(100, scans.count { it == setOf<CaptureDelivery>(CaptureDelivery.Waiting(WaitReason.NOT_READY)) })

        graph.start()
        poller.scanOnce()
        assertFalse(file.exists())
        assertEquals(listOf("a private thought"), graph.journalLines())
        assertEquals(emptySet(), scans.last())
    }

    @Test
    fun two_running_copies_add_a_file_to_one_graph() = runBlocking<Unit> {
        val first = openGraph()
        val second = openGraph()
        val firstCaptures = ExternalCaptureWriter(first.fileSystem, first.hooks, folder.toString()).apply { attachGraphManager(first.graphManager) }
        val secondCaptures = ExternalCaptureWriter(second.fileSystem, second.hooks, folder.toString()).apply { attachGraphManager(second.graphManager) }
        val file = leave("once")

        // While the first copy is at it, the second leaves it alone.
        firstCaptures.exclusively { poller(secondCaptures).scanOnce() }
        assertTrue(file.exists())

        poller(firstCaptures).scanOnce()
        poller(secondCaptures).scanOnce()
        assertEquals(listOf("once"), first.journalLines())
        assertFalse(Files.exists(second.journalFile()))
    }

    @Test
    fun a_folder_that_cannot_be_locked_still_works() = runBlocking<Unit> {
        val graph = openGraph()
        Files.createDirectory(folder.resolve("capture.lock")) // Opening it as a file fails, like on a drive without locks.
        leave("one")
        leave("two")
        val captures = ExternalCaptureWriter(graph.fileSystem, graph.hooks, folder.toString()).apply { attachGraphManager(graph.graphManager) }

        val lines = logged { poller(captures).scanOnce() }

        assertEquals(setOf("one", "two"), graph.journalLines().toSet())
        assertEquals(1, lines.count { "No lock" in it })
    }

    private suspend fun logged(block: suspend () -> Unit): List<String> {
        val lines = CopyOnWriteArrayList<String>()
        val sink = object : LogSink {
            override fun write(entry: LogEntry, formatted: String) { lines += "${entry.message} ${entry.throwable?.message.orEmpty()}" }
        }
        LogManager.addSink(sink)
        try { block() } finally { LogManager.removeSink(sink) }
        return lines
    }
}

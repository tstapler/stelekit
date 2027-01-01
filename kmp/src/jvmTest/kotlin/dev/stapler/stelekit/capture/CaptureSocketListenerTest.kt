// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.capture

import dev.stapler.stelekit.repository.GraphBackend
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.Channels
import java.nio.channels.SocketChannel
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.exists
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Rule

/** [CaptureSocketListener] over a real bound socket in a temp folder, writing to a real open graph. */
class CaptureSocketListenerTest {

    @get:Rule
    val graphs = OpenGraphs()

    private val socketPath: Path = OpenGraphFixture.newFolder("capture-listener").resolve("stelekit.sock")

    private fun listening(captures: ExternalCaptureWriter, test: (CaptureSocketListener) -> Unit) {
        val listener = CaptureSocketListener(captures, socketPath.toString())
        listener.start()
        try { test(listener) } finally { listener.stop() }
    }

    private suspend fun openGraph() = graphs.open(backend = GraphBackend.IN_MEMORY)

    private fun exchange(payload: ByteArray): String = SocketChannel.open(UnixDomainSocketAddress.of(socketPath)).use { channel ->
        val message = ByteBuffer.wrap(payload)
        while (message.hasRemaining()) channel.write(message)
        channel.shutdownOutput()
        Channels.newInputStream(channel).readBytes().decodeToString()
    }

    private fun exchange(pending: PendingCaptureFile): CaptureDelivery =
        Json.decodeFromString(exchange((pending.encode() + "\n").toByteArray()))

    @Test
    fun a_capture_is_written_and_answered_in_one_line() = runBlocking<Unit> {
        val graph = openGraph()
        listening(graph.captures()) {
            val answer = exchange((capture("Buy milk").encode() + "\n").toByteArray())
            assertEquals("""{"type":"written"}""" + "\n", answer)
        }
        assertEquals(listOf("Buy milk"), graph.journalLines())
    }

    @Test
    fun a_capture_that_has_to_wait_is_not_called_written() = runBlocking<Unit> {
        val graph = openGraph()
        graph.hooks.binding.value?.let(graph.hooks::unregister)
        listening(graph.captures()) { assertEquals(CaptureDelivery.Waiting(WaitReason.NOT_READY), exchange(capture("x"))) }
    }

    @Test
    fun the_longest_selection_with_the_worst_escaping_fits() = runBlocking<Unit> {
        val graph = openGraph()
        val text = "\u0001".repeat(WebClipFormatter.MAX_TEXT_CHARS)
        listening(graph.captures()) { assertEquals(CaptureDelivery.Written(), exchange(capture(text))) }
    }

    // A reset only happens when the server closes with unread input, which depends on read chunking; repeat to hit it.
    @Test
    fun too_much_or_nonsense_is_refused_without_breaking_the_connection() = runBlocking<Unit> {
        val graph = openGraph()
        listening(graph.captures()) {
            val oversized = ByteArray(1_500_000) { 'a'.code.toByte() }
            repeat(30) { i -> assertEquals("ERR\n", exchange(oversized), "iteration $i") }
            assertEquals("ERR\n", exchange("not json\n".toByteArray()))
            assertEquals("ERR\n", exchange("""{"captureId":"1","text":"x","capturedAt":""}""".toByteArray() + '\n'.code.toByte()))
            assertEquals(CaptureDelivery.Written(), exchange(capture("still there")))
        }
        assertEquals(listOf("still there"), graph.journalLines())
    }

    @Test
    fun a_sender_that_says_nothing_holds_up_nobody() = runBlocking<Unit> {
        val graph = openGraph()
        listening(graph.captures()) {
            SocketChannel.open(UnixDomainSocketAddress.of(socketPath)).use {
                assertEquals(CaptureDelivery.Written(), exchange(capture("meanwhile")))
            }
        }
    }

    @Test
    fun a_file_left_by_a_crash_is_replaced() = runBlocking<Unit> {
        val graph = openGraph()
        Files.writeString(socketPath, "stale")
        listening(graph.captures()) { assertEquals(CaptureDelivery.Written(), exchange(capture("x"))) }
        assertFalse(socketPath.exists())
    }

    @Test
    fun a_second_running_copy_leaves_the_first_ones_socket_alone() = runBlocking<Unit> {
        val first = openGraph()
        val second = openGraph()
        listening(first.captures()) {
            listening(second.captures()) { assertEquals(CaptureDelivery.Written(), exchange(capture("one"))) }
            assertEquals(CaptureDelivery.Written(), exchange(capture("two")))
        }
        assertEquals(listOf("one", "two"), first.journalLines())
        assertFalse(Files.exists(second.journalFile()))
    }

    @Test
    fun only_its_owner_can_use_the_socket() = runBlocking<Unit> {
        if ("posix" !in FileSystems.getDefault().supportedFileAttributeViews()) return@runBlocking
        listening(openGraph().captures()) {
            assertEquals(PosixFilePermissions.fromString("rw-------"), Files.getPosixFilePermissions(socketPath))
            assertTrue(socketPath.exists())
        }
    }
}

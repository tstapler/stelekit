// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.capture

import kotlinx.coroutines.runBlocking
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.Channels
import java.nio.channels.ServerSocketChannel
import java.nio.file.Path
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.Rule

/** The sender's side of the capture socket, also against an app of another version. */
class CaptureSocketClientTest {

    @get:Rule
    val graphs = OpenGraphs()

    private fun newSocketPath(): Path = OpenGraphFixture.newFolder("capture-client").resolve("stelekit.sock")

    /** An app that reads one capture and gives [answer], or none. */
    private fun answering(answer: String?, test: (String) -> Unit) {
        val path = newSocketPath()
        ServerSocketChannel.open(StandardProtocolFamily.UNIX).use { server ->
            server.bind(UnixDomainSocketAddress.of(path))
            val app = thread(isDaemon = true) {
                runCatching {
                    server.accept().use {
                        Channels.newInputStream(it).readBytes()
                        if (answer == null) Thread.currentThread().join() else it.write(ByteBuffer.wrap(answer.toByteArray()))
                    }
                }
            }
            test(path.toString())
            app.interrupt()
        }
    }

    @Test
    fun the_running_app_says_that_it_is_written() = runBlocking<Unit> {
        val graph = graphs.open()
        val path = newSocketPath().toString()
        val listener = CaptureSocketListener(graph.captures(), path)
        listener.start()
        try {
            assertEquals(CaptureDelivery.Written(), CaptureSocketClient.send(capture("Buy milk"), path, timeoutMs = 10_000))
            assertEquals(listOf("Buy milk"), graph.journalLines())
        } finally {
            listener.stop()
        }
    }

    @Test
    fun with_no_app_it_waits_for_one() {
        val answer = CaptureSocketClient.send(capture("Buy milk"), newSocketPath().toString())
        assertEquals(CaptureDelivery.Waiting(WaitReason.NOT_RUNNING), answer)
    }

    @Test
    fun an_answer_it_cannot_trust_leaves_the_capture_with_the_sender() {
        val kept = CaptureDelivery.Waiting(WaitReason.NOT_READY)
        for (answer in listOf("ERR\n", "", "{}", """{"type":"written-tomorrow"}""", """{"type":"waiting","reason":"NEW_REASON"}""")) {
            answering(answer) { assertEquals(kept, CaptureSocketClient.send(capture("x"), it, timeoutMs = 10_000), answer) }
        }
        answering(null) { assertEquals(kept, CaptureSocketClient.send(capture("x"), it, timeoutMs = 300)) }
    }

    @Test
    fun an_app_from_before_the_named_answers_is_understood() {
        answering("OK\n") { assertEquals(CaptureDelivery.Written(), CaptureSocketClient.send(capture("x"), it, timeoutMs = 10_000)) }
    }
}

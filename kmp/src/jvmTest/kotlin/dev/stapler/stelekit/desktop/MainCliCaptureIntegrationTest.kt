// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.desktop

import dev.stapler.stelekit.capture.CaptureDelivery
import dev.stapler.stelekit.capture.CaptureSocketListener
import dev.stapler.stelekit.capture.OpenGraphFixture
import dev.stapler.stelekit.capture.OpenGraphs
import dev.stapler.stelekit.capture.PendingCaptureFile
import dev.stapler.stelekit.capture.RefuseReason
import dev.stapler.stelekit.capture.WaitReason
import dev.stapler.stelekit.capture.runHeadlessCapture
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.PrintStream
import java.nio.file.Files
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.Rule

/**
 * `stelekit --capture-text "..."`, which the browser's host shares: everything that `main()` calls for it, without
 * `main()` itself, whose other branch opens a window.
 */
class MainCliCaptureIntegrationTest {

    @get:Rule
    val graphs = OpenGraphs()

    private val socket = OpenGraphFixture.newFolder("cli-socket").resolve("stelekit.sock").toString()
    private val folder = OpenGraphFixture.newFolder("cli-pending")

    private fun headless(text: String) = runHeadlessCapture(text, socket, folder.toString(), timeoutMs = 10_000)

    private fun waiting() = folder.listDirectoryEntries("*.json").map { PendingCaptureFile.decode(it.readText()).text }

    private fun withApp(graph: OpenGraphFixture, test: () -> Unit) {
        val listener = CaptureSocketListener(graph.captures(), socket)
        listener.start()
        try { test() } finally { listener.stop() }
    }

    @Test
    fun the_running_app_writes_it_and_no_file_is_left() = runBlocking<Unit> {
        val graph = graphs.open()
        withApp(graph) { assertEquals(CaptureDelivery.Written(), headless("to the app")) }
        assertEquals(emptyList(), waiting())
        assertEquals(listOf("to the app"), graph.journalLines())
    }

    @Test
    fun without_the_app_it_waits_as_a_file() {
        assertEquals(CaptureDelivery.Waiting(WaitReason.NOT_RUNNING), headless("for later"))
        assertEquals(listOf("for later"), waiting())
    }

    @Test
    fun what_the_app_cannot_write_now_waits_as_a_file() = runBlocking<Unit> {
        val graph = graphs.open()
        graph.hasUnsavedTyping = true
        withApp(graph) {
            graph.hooks.binding.value?.let(graph.hooks::unregister)
            assertEquals(CaptureDelivery.Waiting(WaitReason.NOT_READY), headless("for later"))
        }
        assertEquals(listOf("for later"), waiting())
    }

    @Test
    fun what_is_refused_leaves_no_copy() = runBlocking<Unit> {
        val graph = graphs.open()
        graph.graphManager.removeGraph(graph.id)
        withApp(graph) { assertEquals(CaptureDelivery.Refused(RefuseReason.NO_GRAPH), headless("nowhere to go")) }
        assertEquals(emptyList(), waiting())
    }

    @Test
    fun it_prints_what_really_happened() {
        fun run(capture: (String) -> CaptureDelivery): Triple<Int, String, String> {
            val out = ByteArrayOutputStream()
            val err = ByteArrayOutputStream()
            val code = runCaptureTextCli("x", PrintStream(out), PrintStream(err), capture)
            return Triple(code, out.toString().trim(), err.toString().trim())
        }
        assertEquals(Triple(0, "Saved to today's journal.", ""), run { CaptureDelivery.Written() })
        assertEquals(Triple(0, "Saved to Work's journal.", ""), run { CaptureDelivery.Written("Work") })
        for (reason in WaitReason.entries) {
            val (code, out, err) = run { CaptureDelivery.Waiting(reason, "Work") }
            assertEquals(Triple(0, "Queued. It goes in today's journal", ""), Triple(code, out.take(34), err), "$reason")
        }
        for (reason in RefuseReason.entries) {
            val (code, out, err) = run { CaptureDelivery.Refused(reason) }
            assertEquals(Triple(1, "", "Couldn't save:"), Triple(code, out, err.take(14)), "$reason")
        }
        assertEquals(1, run { throw IOException("disk full") }.first)
    }

    @Test
    fun a_folder_that_cannot_be_written_is_an_error_and_not_a_promise() {
        val file = OpenGraphFixture.newFolder("cli-broken").resolve("file").also { Files.writeString(it, "") }
        val code = runCaptureTextCli("x", PrintStream(ByteArrayOutputStream()), PrintStream(ByteArrayOutputStream())) {
            runHeadlessCapture(it, socket, file.toString())
        }
        assertEquals(1, code)
    }
}

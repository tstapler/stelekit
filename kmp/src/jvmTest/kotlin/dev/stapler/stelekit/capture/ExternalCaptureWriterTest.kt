// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.capture

import dev.stapler.stelekit.capture.CaptureDelivery.Refused
import dev.stapler.stelekit.capture.CaptureDelivery.Waiting
import dev.stapler.stelekit.capture.CaptureDelivery.Written
import dev.stapler.stelekit.model.GraphId
import dev.stapler.stelekit.platform.PlatformFileSystem
import dev.stapler.stelekit.repository.GraphBackend
import dev.stapler.stelekit.ui.fixtures.InMemorySettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Rule

/** Captures from another program: which graph they land in, what is refused, and that none is lost when several arrive at once. */
class ExternalCaptureWriterTest {

    @get:Rule
    val graphs = OpenGraphs()

    private val settings = CaptureTargetSettings(InMemorySettings())
    private val sentToClosed = mutableListOf<Pair<GraphId, String>>()

    private fun closedGraphs(outcome: (GraphId) -> AppendOutcome) = object : OffGraphContentRoute {
        override suspend fun appendContent(graphId: GraphId, content: ShareContent, captureId: String?): AppendOutcome {
            sentToClosed += graphId to content.text
            return outcome(graphId)
        }
    }

    private suspend fun openGraph() = graphs.open(backend = GraphBackend.IN_MEMORY)

    /** Registers a second graph in [folder] and chooses it for captures. */
    private suspend fun OpenGraphFixture.choose(folder: Path): GraphId {
        fileSystem.registerGraphRoot(folder.toString())
        return graphManager.addGraph(folder.toString()).also { settings.defaultGraphId = it }
    }

    private fun OpenGraphFixture.writer(outcome: (GraphId) -> AppendOutcome = { AppendOutcome.AppendedOffGraph(it, "journal.md") }) =
        captures(settings).apply { attachClosedGraphRoute(closedGraphs(outcome)) }

    @Test
    fun without_a_chosen_graph_it_writes_the_open_one() = runBlocking<Unit> {
        val graph = openGraph()
        assertEquals(Written(), graph.writer().write(capture("here")))
        assertEquals(listOf("here"), graph.journalLines())
        assertEquals(emptyList(), sentToClosed)
    }

    @Test
    fun the_graph_chosen_for_captures_wins_over_the_open_one() = runBlocking<Unit> {
        val graph = openGraph()
        val chosen = graph.choose(OpenGraphFixture.newFolder("Work"))

        val delivery = graph.writer().write(capture("there"))

        assertEquals(Written(graph.graphManager.getGraphInfo(chosen)?.displayName), delivery)
        assertEquals(listOf(chosen to "there"), sentToClosed)
        assertFalse(Files.exists(graph.journalFile()))
    }

    @Test
    fun a_closed_graph_that_cannot_take_it_now_says_why_and_nothing_else_keeps_it() = runBlocking<Unit> {
        val graph = openGraph()
        val name = graph.graphManager.getGraphInfo(graph.choose(OpenGraphFixture.newFolder("Work")))?.displayName
        val expected = mapOf(
            AppendOutcome.Deferred(OffGraphCapture.REASON_TARGET_BUSY) to WaitReason.NOT_READY,
            AppendOutcome.Deferred(OffGraphCapture.REASON_PERMISSION) to WaitReason.FOLDER_UNAVAILABLE,
            AppendOutcome.Deferred(OffGraphCapture.REASON_NOT_ROUND_TRIPPABLE, permanent = true) to WaitReason.NEEDS_OPEN_GRAPH,
            AppendOutcome.Failed("broken") to WaitReason.WRITE_FAILED,
        )
        for ((outcome, reason) in expected) assertEquals(Waiting(reason, name), graph.writer { outcome }.write(capture("x")))
    }

    @Test
    fun a_missing_folder_is_not_made_anew() = runBlocking<Unit> {
        val graph = openGraph()
        val folder = OpenGraphFixture.newFolder("usb-stick")
        graph.choose(folder)
        Files.delete(folder)

        val delivery = graph.writer().write(capture("x"))

        assertEquals(WaitReason.FOLDER_UNAVAILABLE, (delivery as Waiting).reason)
        assertEquals(emptyList(), sentToClosed)
        assertFalse(Files.exists(folder))
    }

    @Test
    fun an_encrypted_graph_never_gets_plain_text() = runBlocking<Unit> {
        val graph = openGraph()
        val folder = OpenGraphFixture.newFolder("vault")
        Files.writeString(folder.resolve(".stele-vault"), "{}")
        val chosen = graph.choose(folder)
        val info = requireNotNull(graph.graphManager.getGraphInfo(chosen))
        assertTrue(info.isParanoidMode, "the vault file must mark the graph as encrypted, or this tests nothing")

        assertEquals(Refused(RefuseReason.ENCRYPTED_GRAPH, info.displayName), graph.writer().write(capture("secret")))
        assertEquals(emptyList(), sentToClosed)
    }

    @Test
    fun captures_arriving_together_all_reach_the_file() = runBlocking<Unit> {
        val graph = openGraph()
        val writer = graph.writer()
        val texts = List(20) { "capture number $it." }

        texts.map { async(Dispatchers.Default) { writer.write(capture(it)) } }.awaitAll()

        assertEquals(texts.toSet(), graph.journalLines().toSet())
    }

    @Test
    fun before_the_app_is_ready_it_waits() = runBlocking<Unit> {
        val folder = OpenGraphFixture.newFolder("captures").toString()
        val writer = ExternalCaptureWriter(PlatformFileSystem(), ActiveWriteHooks(), folder)
        assertFalse(writer.isReady)
        assertEquals(Waiting(WaitReason.NOT_READY), writer.write(capture("early")))

        // The graph manager is there, but the editor isn't composed yet.
        val graph = openGraph()
        graph.hooks.binding.value?.let(graph.hooks::unregister)
        assertEquals(Waiting(WaitReason.NOT_READY), graph.writer().write(capture("early")))
        assertFalse(Files.exists(graph.journalFile()))
    }
}

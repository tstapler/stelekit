// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.capture

import dev.stapler.stelekit.db.DriverFactory
import dev.stapler.stelekit.db.GraphManager
import dev.stapler.stelekit.model.GraphId
import dev.stapler.stelekit.platform.PlatformFileSystem
import dev.stapler.stelekit.repository.GraphBackend
import dev.stapler.stelekit.ui.fixtures.FakeFileSystem
import dev.stapler.stelekit.ui.fixtures.InMemorySettings
import dev.stapler.stelekit.util.UuidGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Captures from another process: which graph they land in, and that none is lost when several arrive at once. */
class ExternalCaptureWriterTest {

    private class NonVaultFakeFileSystem : FakeFileSystem() {
        override fun fileExists(path: String): Boolean = false
    }

    private val settings = CaptureTargetSettings(InMemorySettings())
    private val offGraph = mutableListOf<Pair<GraphId, String>>()
    private val graphManager = GraphManager(InMemorySettings(), DriverFactory(), NonVaultFakeFileSystem(), defaultBackend = GraphBackend.IN_MEMORY)

    private suspend fun openGraph(): Path {
        val path = Files.createTempDirectory("external-captures")
        graphManager.switchGraph(graphManager.addGraph(path.toString()))
        graphManager.awaitPendingMigration()
        return path
    }

    private fun writerFor(openGraph: Path): ExternalCaptureWriter {
        val fileSystem = PlatformFileSystem.withRoot(openGraph.toString())
        val route = OffGraphAppendRoute { graphId, text, _ ->
            offGraph += graphId to text
            AppendOutcome.AppendedOffGraph(graphId, "journal.md")
        }
        return ExternalCaptureWriter(fileSystem).apply {
            attachGraphManager(graphManager)
            attachAppender(JournalAppender(graphManager, fileSystem, route))
            attachTargetSettings(settings)
        }
    }

    private fun capture(text: String) = PendingCaptureFile(UuidGenerator.generateV7(), text, capturedAt = "")

    private fun notes(graph: Path): String = Files.walk(graph).use { paths ->
        paths.filter { it.toString().endsWith(".md") }.map(Files::readString).toList()
    }.joinToString("\n")

    @Test
    fun without_a_chosen_graph_it_writes_the_open_one() = runBlocking {
        val open = openGraph()
        assertIs<AppendOutcome.Appended>(writerFor(open).write(capture("here")))
        assertTrue("- here" in notes(open))
        assertEquals(emptyList(), offGraph)
    }

    @Test
    fun the_graph_chosen_for_captures_wins_over_the_open_one() = runBlocking {
        val chosen = graphManager.addGraph(Files.createTempDirectory("external-captures-chosen").toString())
        val open = openGraph()
        settings.defaultGraphId = chosen

        assertTrue(writerFor(open).write(capture("there")).isSafe)

        assertEquals(listOf(chosen to "there"), offGraph)
        assertFalse("there" in notes(open))
    }

    @Test
    fun captures_arriving_together_all_reach_the_file() = runBlocking {
        val open = openGraph()
        val writer = writerFor(open)
        val texts = List(20) { "capture number $it." }

        texts.map { async(Dispatchers.Default) { writer.write(capture(it)) } }.awaitAll()

        val onDisk = notes(open)
        for (text in texts) assertTrue("- $text" in onDisk, "$text is missing from:\n$onDisk")
    }

    @Test
    fun before_the_app_is_ready_nothing_is_called_safe() = runBlocking {
        val writer = ExternalCaptureWriter(PlatformFileSystem())
        assertFalse(writer.isReady)
        assertFalse(writer.write(capture("early")).isSafe)
    }
}

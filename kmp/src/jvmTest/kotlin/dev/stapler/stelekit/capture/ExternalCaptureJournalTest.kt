// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.capture

import dev.stapler.stelekit.capture.CaptureDelivery.Waiting
import dev.stapler.stelekit.capture.CaptureDelivery.Written
import dev.stapler.stelekit.model.BlockUuid
import dev.stapler.stelekit.model.EffectiveNotesPath
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Rule

/**
 * A capture from another program must add one bullet to the journal and do nothing else to it. Real files and database,
 * because each of these once failed through the gap between the two.
 */
class ExternalCaptureJournalTest {

    @get:Rule
    val graphs = OpenGraphs()

    private suspend fun OpenGraphFixture.save(text: String, id: String? = null) =
        captures().write(if (id == null) capture(text) else capture(text, id))

    private fun idAt(day: LocalDate, time: LocalTime): String {
        val hex = "%012x".format(day.atTime(time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
        return "${hex.take(8)}-${hex.drop(8)}-7000-8000-000000000001"
    }

    @Test
    fun externalCapture_should_KeepLinesOnlyTheFileHas_When_JournalChangedOnDisk() = runBlocking<Unit> {
        val graph = graphs.open(OpenGraphFixture.today("- one\n"))
        graph.changeOutside(graph.journalFile(), "- one\n- from my phone\n")

        assertEquals(Waiting(WaitReason.UNREAD_DISK_CHANGE), graph.save("early"))
        assertEquals(listOf("one", "from my phone"), graph.journalLines())

        graph.readOutsideChange(graph.journalFile())
        assertEquals(Written(), graph.save("late"))
        assertEquals(listOf("one", "from my phone", "late"), graph.journalLines())
    }

    @Test
    fun externalCapture_should_KeepBulletsAndFileName_When_DatabaseHasNoSuchJournal() = runBlocking<Unit> {
        for (separator in "_-") {
            val graph = graphs.open()
            val file = graph.journalFile(separator = separator)
            graph.changeOutside(file, "- synced a moment ago\n")

            assertEquals(Waiting(WaitReason.UNREAD_DISK_CHANGE), graph.save("early"))
            graph.readOutsideChange(file)
            assertEquals(Written(), graph.save("late"))

            val files = Files.list(graph.folder.resolve("journals")).use { all -> all.filter { it.toString().endsWith(".md") }.toList() }
            assertEquals(listOf(file), files)
            val text = Files.readString(file)
            assertTrue("- synced a moment ago" in text && "- late" in text, text)
        }
    }

    /** Another device wrote today's journal while the app was closed, and the app made its own page for today at the start. */
    @Test
    fun externalCapture_should_KeepTheSyncedLines_When_TheAppMadeTodaysPageFirst() = runBlocking<Unit> {
        for (separator in "_-") {
            val yesterday = "journals/${LocalDate.now().minusDays(1).toString().replace('-', '_')}.md"
            val graph = graphs.open(mapOf(yesterday to "- old\n"))
            val file = graph.journalFile(separator = separator)
            graph.start(beforeFiles = {
                graph.journalPage()
                Files.writeString(file, "- synced while it was closed\n")
                file.toFile().setLastModified(System.currentTimeMillis() - 60_000)
            })

            assertEquals(Written(), graph.save("from Chrome"))

            val text = Files.readString(file)
            assertTrue("- synced while it was closed" in text && "- from Chrome" in text, text)
            val today = Files.list(graph.folder.resolve("journals")).use { all -> all.filter { "$it".endsWith(".md") }.count() }
            assertEquals(2, today, "one file for yesterday and one for today")
        }
    }

    @Test
    fun captureDelivery_should_KeepOneBulletAndTheUsersEdit_When_JournalIsReReadBeforeTheReplay() = runBlocking<Unit> {
        val graph = graphs.open(OpenGraphFixture.today("- one\n"))
        val sent = capture("read this")
        assertEquals(Written(), graph.captures().write(sent))

        graph.changeOutside(graph.journalFile(), graph.journal().replace("- read this", "- read this on Sunday"))
        graph.readOutsideChange(graph.journalFile())

        assertEquals(Written(), graph.captures().write(sent))
        assertEquals(listOf("one", "read this on Sunday"), graph.journalLines())
        assertEquals(1, graph.blocks().count { it.uuid == BlockUuid(sent.captureId) })
    }

    @Test
    fun editorSave_should_Succeed_When_ACaptureWasAddedToTheOpenJournal() = runBlocking<Unit> {
        val graph = graphs.open(OpenGraphFixture.today("- one\n"))
        assertEquals(Written(), graph.save("from Chrome"))

        val page = graph.journalPage()
        val edited = graph.blocks().map { if (it.content == "one") it.copy(content = "one, edited") else it }
        val saved = graph.writer.savePage(page, edited, EffectiveNotesPath(graph.folder.toString()))

        assertTrue(saved.isRight())
        assertEquals(emptyList(), graph.conflicts)
        assertEquals(listOf("one, edited", "from Chrome"), graph.journalLines())
    }

    /** The app's own save doesn't return all of these as they were typed; a capture must not add to that, nor be refused. */
    @Test
    fun externalCapture_should_OnlyAddItsBullet_When_JournalHasQuoteRuleListHeadingTable() = runBlocking<Unit> {
        val old = listOf("> a quote", "---", "1. first", "## A heading", "| a | b |", "TODO call", "text with [[Page]] and #tag")
        val graph = graphs.open(OpenGraphFixture.today(old.joinToString("\n") { "- $it" } + "\n"))
        graph.writer.savePage(graph.journalPage(), graph.blocks(), EffectiveNotesPath(graph.folder.toString()))
        val savedByTheEditor = graph.journal()

        val sent = capture("new")
        assertEquals(Written(), graph.captures().write(sent))

        assertEquals(savedByTheEditor.trimEnd() + "\n- new\n\tid:: ${sent.captureId}", graph.journal().trimEnd())
    }

    @Test
    fun externalCapture_should_RepairTheFile_When_TheAppStoppedBeforeIt() = runBlocking<Unit> {
        val graph = graphs.open(OpenGraphFixture.today("- one\n"))
        val sent = capture("kept in the database only")
        val before = graph.journal()
        assertEquals(Written(), graph.captures().write(sent))
        // The stop: the row is there, the file is as it was, and the app knows that state of the file.
        Files.writeString(graph.journalFile(), before)
        graph.loader.markFileWrittenByUs(graph.journalFile().toString())

        assertEquals(Written(), graph.captures().write(sent))
        assertEquals(listOf("one", "kept in the database only"), graph.journalLines())
    }

    @Test
    fun externalCapture_should_KeepWhatTheUserPutUnderIt_When_TheFileIsWrittenLater() = runBlocking<Unit> {
        val graph = graphs.open(OpenGraphFixture.today("- one\n"))
        val sent = capture("read this")
        val before = graph.journal()
        assertEquals(Written(), graph.captures().write(sent))
        val captured = graph.blocks().single { it.uuid == BlockUuid(sent.captureId) }
        val note = captured.copy(
            uuid = BlockUuid("00000000-0000-4000-8000-000000000001"), parentUuid = captured.uuid, level = captured.level + 1,
            content = "my note on it", properties = emptyMap(),
        )
        assertTrue(graph.repos.writeActor!!.saveBlock(note).isRight())
        Files.writeString(graph.journalFile(), before)
        graph.loader.markFileWrittenByUs(graph.journalFile().toString())

        assertEquals(Written(), graph.captures().write(sent))
        assertEquals(listOf("one", "read this", "my note on it"), graph.journalLines())
    }

    /** The editor read its blocks before the capture and writes them after it, over the file. */
    @Test
    fun externalCapture_should_NotSayWritten_When_AnEditorSaveWasAlreadyOnItsWay() = runBlocking<Unit> {
        val graph = graphs.open(OpenGraphFixture.today("- one\n"))
        val sent = capture("from Chrome")
        graph.typingSeen = ArrayDeque(listOf(false, true))
        assertEquals(Waiting(WaitReason.PAGE_BUSY), OpenGraphCaptureWriter(graph.graphManager, graph.hooks).write(graph.id, sent.text, sent.captureId))
    }

    @Test
    fun externalCapture_should_UseTheDayOfTheSave_When_AddedLater() = runBlocking<Unit> {
        val graph = graphs.open()
        val yesterday = LocalDate.now().minusDays(1)

        assertEquals(Written(), graph.save("late at night", idAt(yesterday, LocalTime.of(23, 59))))

        assertEquals(listOf("late at night"), graph.journalLines(yesterday))
        assertFalse(Files.exists(graph.journalFile()) && "late at night" in graph.journal())
    }

    @Test
    fun externalCapture_should_WaitAndLeaveTheFile_When_ItHasConflictMarkers() = runBlocking<Unit> {
        val graph = graphs.open(OpenGraphFixture.today("- one\n"))
        val broken = "<<<<<<< HEAD\n- one\n=======\n- two\n>>>>>>> other\n"
        graph.changeOutside(graph.journalFile(), broken)
        graph.lookAtEveryFile()

        assertEquals(Waiting(WaitReason.UNREAD_DISK_CHANGE), graph.save("new"))
        assertEquals(broken, graph.journal())
    }

    @Test
    fun externalCapture_should_BeAdded_When_TheAppWasRestarted() = runBlocking<Unit> {
        val graph = graphs.open(OpenGraphFixture.today("- one\n"))
        assertEquals(Written(), graph.save("before"))
        graph.start()
        assertEquals(Written(), graph.save("after"))
        graph.changeOutside(graph.journalFile(), graph.journal() + "- while it was closed\n")
        graph.start()
        assertEquals(Written(), graph.save("last"))
        assertEquals(listOf("one", "before", "after", "while it was closed", "last"), graph.journalLines())
    }

    @Test
    fun externalCapture_should_BeTheJournalsOnlyText_When_ThereWasNoJournal() = runBlocking<Unit> {
        val graph = graphs.open()
        assertEquals(Written(), graph.save("first of the day"))
        assertEquals(listOf("first of the day"), graph.journalLines())
        val page = graph.repos.pageRepository.getJournalPages(10, 0).first().getOrNull().orEmpty()
        assertEquals(1, page.size)
    }

    @Test
    fun write_should_WaitPageBusy_When_JournalHasUnsavedTyping() = runBlocking<Unit> {
        val graph = graphs.open(OpenGraphFixture.today("- one\n"))
        graph.hasUnsavedTyping = true
        assertEquals(Waiting(WaitReason.PAGE_BUSY), graph.save("too soon"))
        assertEquals(listOf("one"), graph.journalLines())
        graph.hasUnsavedTyping = false
        assertEquals(Written(), graph.save("now"))
    }
}

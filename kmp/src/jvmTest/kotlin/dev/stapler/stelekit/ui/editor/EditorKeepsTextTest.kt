// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

// jvmTest-reason: desktop-only (the real screen over real SQLite through the JDBC driver, fed Compose Desktop's keyboard commands)
package dev.stapler.stelekit.ui.editor

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import dev.stapler.stelekit.llm.LlmSuggestionWriter
import dev.stapler.stelekit.llm.PendingLlmSuggestion
import dev.stapler.stelekit.model.EffectiveNotesPath
import dev.stapler.stelekit.ui.screens.FormatAction
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.Rule

/** On a single page. */
class PageEditorKeepsTextTest : EditorKeepsTextContract(journal = false)

/** The same on the journal, which wires the editor separately. */
class JournalEditorKeepsTextTest : EditorKeepsTextContract(journal = true)

/**
 * A line opens with the text that is saved, whatever wrote it last, and typing never brings an older text back.
 *
 * The case that prompted this: an accepted page suggestion showed its brackets until the line was opened, then the
 * editor showed the text from before the link, and one keystroke saved that.
 */
abstract class EditorKeepsTextContract(private val journal: Boolean) {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var rig: EditorRig

    private fun rig(vararg lines: String) = EditorRig(rule, *lines, journal = journal).also { rig = it }.show()

    @AfterTest
    fun close() = rig.close()

    private fun shown(text: String) = rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    /** Opens [line], types at its end, and checks that nothing but the typed character changed. */
    private fun assertOpensAndKeeps(line: String, vararg others: String) {
        rig.tapLine(line)
        rig.assertField(line)
        rig.select(line.length)
        rig.type("!")
        rig.assertSaved("$line!", *others)
        rig.assertField("$line!")
    }

    @Test
    fun `accepted suggestion`() {
        rig("met Ada today", "other")
        rig.suggestPage("Ada")
        rig.settle { rig.tapWord("met Ada today", "Ada"); shown("Link as [[Ada]]") }
        rule.onNodeWithText("Link").performClick()
        rig.assertSaved("met [[Ada]] today", "other")
        assertOpensAndKeeps("met [[Ada]] today", "other")
    }

    @Test
    fun `suggestions accepted one after another`() {
        rig("met Ada, then Ada again", "Ada called")
        rig.suggestPage("Ada")
        rig.settle {
            rule.onNodeWithText("Ada called").performTouchInput { longClick(center.copy(x = 10f)) }
            shown("Navigate all suggestions…")
        }
        rule.onNodeWithText("Navigate all suggestions…").performClick()
        repeat(3) { rule.onNodeWithText("Link  (↵)").performClick(); rule.waitForIdle() }
        // The second match of the first line has moved by the brackets of the first.
        rig.assertSaved("met [[Ada]], then [[Ada]] again", "[[Ada]] called")
        assertOpensAndKeeps("met [[Ada]], then [[Ada]] again", "[[Ada]] called")
    }

    @Test
    fun `accepted AI suggestion`() {
        rig("met Ada today", "other")
        val writer = LlmSuggestionWriter(
            rig.pageRepo, rig.blockRepo, rig.writer, editBlock = rig.manager::replaceContentIfUnchanged,
        )
        val suggestion = PendingLlmSuggestion.UnlinkedReference(
            id = "s1", graphId = "g", sourceProviderId = "test", proposedAtEpochMs = 0, rationale = null,
            pageUuid = rig.pageUuid.value, blockUuid = rig.uuid(0).value, targetPageName = "Ada",
            matchStart = 4, matchEnd = 7, currentContentSnapshot = "met Ada today",
        )
        assertTrue(runBlocking { writer.materializeAndWrite(suggestion, EffectiveNotesPath("/graph")) }.isRight())
        rig.assertSaved("met [[Ada]] today", "other")
        assertOpensAndKeeps("met [[Ada]] today", "other")
        // The line has moved on, so the same suggestion again must not be written over it.
        assertTrue(runBlocking { writer.materializeAndWrite(suggestion, EffectiveNotesPath("/graph")) }.isLeft())
        rig.assertSaved("met [[Ada]] today!", "other")
    }

    @Test
    fun `link from the picker`() {
        rig("met Ada today", "other")
        rig.tapLine("met Ada today")
        rig.select(13)
        rig.type("!!")
        rig.assertSaved("met Ada today!!", "other")
        rig.manager.acceptLinkPickerResult(rig.uuid(0), "Ada", 4..7, null)
        rig.assertFieldAndCursor("met [[Ada]]| today!!")
        rig.type(",")
        rig.assertSaved("met [[Ada]], today!!", "other")
    }

    @Test
    fun `text written by another process under a lower version`() {
        rig("alpha", "other")
        rig.tapLine("alpha")
        rig.select(5)
        rig.type("12345")
        rig.assertSaved("alpha12345", "other")
        rig.leaveEditor()
        rig.rewriteElsewhere(0, "from [[Sync]]")
        rig.settle { rig.memory().first() == "from [[Sync]]" }
        assertOpensAndKeeps("from [[Sync]]", "other")
    }

    @Test
    fun `first half of a split line`() {
        rig("hello world", "other")
        rig.tapLine("hello world")
        rule.runOnIdle { rig.manager.splitBlock(rig.uuid(0), 5) }
        rig.assertSaved("hello", "world", "other")
        assertOpensAndKeeps("hello", "world", "other")
    }

    @Test
    fun `joined line`() {
        rig("hello ", "world", "other")
        rig.tapLine("world")
        rule.runOnIdle { rig.manager.mergeBlock(rig.uuid(1)) }
        rig.assertFieldAndCursor("hello |world")
        rig.type("big ")
        rig.assertSaved("hello big world", "other")
    }

    @Test
    fun `undo and redo of typing`() {
        rig("hello world", "other")
        rig.tapLine("hello world")
        rig.select(5)
        rig.type("!?")
        rig.assertSaved("hello!? world", "other")
        rule.runOnIdle { rig.manager.undo() }
        rig.assertFieldAndCursor("hello!| world")
        rule.runOnIdle { rig.manager.undo() }
        rig.assertFieldAndCursor("hello| world")
        rig.assertSaved("hello world", "other")
        rule.runOnIdle { rig.manager.redo() }
        rig.assertFieldAndCursor("hello!| world")
        rig.type("-")
        rig.assertSaved("hello!- world", "other")
    }

    @Test
    fun `undo of an accepted link leaves the line closed`() {
        rig("met Ada today", "other")
        rule.runOnIdle { rig.manager.linkInBlock(rig.uuid(0), "met [[Ada]] today") }
        rig.assertSaved("met [[Ada]] today", "other")
        rule.runOnIdle { rig.manager.undo() }
        rig.assertSaved("met Ada today", "other")
        assertEquals(null, rig.manager.editingBlockUuid.value)
        assertOpensAndKeeps("met Ada today", "other")
    }

    @Test
    fun `toolbar buttons`() {
        rig("alpha beta gamma", "other")
        rig.tapLine("alpha beta gamma")
        rig.select(6, 11)
        rig.manager.requestFormat(FormatAction.LINK)
        rig.assertSaved("alpha [[beta]] gamma", "other")
        rig.manager.requestTodoToggle()
        rig.assertSaved("TODO alpha [[beta]] gamma", "other")
        rig.assertField("TODO alpha [[beta]] gamma")
    }

    @Test
    fun `image goes in where the cursor is`() {
        rig("one ", "two", "other")
        rig.tapLine("two")
        rule.runOnIdle { rig.manager.mergeBlock(rig.uuid(1)) }
        rig.assertFieldAndCursor("one |two")
        rig.type("and ")
        rig.manager.insertTextAtCursor(rig.uuid(0), "![](a.png)")
        rig.assertSaved("one and ![](a.png)two", "other")
        rig.assertFieldAndCursor("one and ![](a.png)|two")
    }
}

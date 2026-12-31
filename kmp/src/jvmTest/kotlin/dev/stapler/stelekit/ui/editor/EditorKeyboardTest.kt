// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

// jvmTest-reason: desktop-only (the real screen over real SQLite through the JDBC driver, fed Compose Desktop's keyboard commands)
package dev.stapler.stelekit.ui.editor

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.CommitTextCommand
import androidx.compose.ui.text.input.DeleteSurroundingTextCommand
import androidx.compose.ui.text.input.FinishComposingTextCommand
import androidx.compose.ui.text.input.SetComposingRegionCommand
import androidx.compose.ui.text.input.SetComposingTextCommand
import androidx.compose.ui.text.input.SetSelectionCommand
import kotlin.test.AfterTest
import kotlin.test.Test
import org.junit.Rule

/**
 * The edits a phone's keyboard sends: words underlined while they are composed, then corrected or committed. Everything from
 * the keyboard connection inwards is the code the phone runs; the keyboard itself is not here.
 */
class EditorKeyboardTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var rig: EditorRig

    private fun open(first: String, vararg rest: String) {
        rig = EditorRig(rule, first.replace("|", ""), *rest).show()
        rig.open(0)
        rig.select(first.indexOf('|'))
    }

    @AfterTest
    fun close() = rig.close()

    private fun compose(word: String) = rig.keyboard(SetComposingTextCommand(word, 1))

    @Test
    fun `composed word is corrected and saved`() {
        open("see |", "other")
        for (part in listOf("t", "te", "teh")) compose(part)
        rig.assertField("see teh")
        rig.keyboard(CommitTextCommand("the", 1), CommitTextCommand(" ", 1))
        rig.assertFieldAndCursor("see the |")
        rig.assertSaved("see the ", "other")
    }

    @Test
    fun `word composed while the database is busy`() {
        open("see |", "other")
        rig.holdWrites()
        for (part in listOf("A", "Ad", "Ada")) compose(part)
        rig.release()
        rig.assertSaved("see Ada", "other")
        // The confirmations that have come in since must not have ended the word: this replaces it, not adds to it.
        compose("Adam")
        rig.keyboard(FinishComposingTextCommand())
        rig.assertFieldAndCursor("see Adam|")
        rig.assertSaved("see Adam", "other")
    }

    @Test
    fun `tapping back into a word and choosing another`() {
        open("met Ada today|", "other")
        rig.keyboard(SetSelectionCommand(6, 6), SetComposingRegionCommand(4, 7))
        rig.keyboard(CommitTextCommand("Adam", 1))
        rig.assertFieldAndCursor("met Adam| today")
        rig.assertSaved("met Adam today", "other")
    }

    @Test
    fun `link typed on the keyboard`() {
        open("see|", "other")
        for (c in " [[Ada]]") rig.keyboard(CommitTextCommand(c.toString(), 1))
        rig.assertSaved("see [[Ada]]", "other")
        rig.keyboard(DeleteSurroundingTextCommand(1, 0))
        rig.assertSaved("see [[Ada]", "other")
    }

    @Test
    fun `bracket over a selected word`() {
        open("see |Ada now", "other")
        rig.keyboard(SetSelectionCommand(4, 8))
        rig.keyboard(CommitTextCommand("[", 1))
        rig.assertField("see [[Ada]] now")
        rig.settle { rig.selection() == TextRange(6, 9) }
        rig.assertSaved("see [[Ada]] now", "other")
    }

    @Test
    fun `undo in the middle of a word`() {
        open("see |", "other")
        for (part in listOf("A", "Ad")) compose(part)
        rig.assertSaved("see Ad", "other")
        rule.runOnIdle { rig.manager.undo() }
        rig.assertFieldAndCursor("see A|")
        rig.keyboard(CommitTextCommand("!", 1))
        rig.assertSaved("see A!", "other")
    }
}

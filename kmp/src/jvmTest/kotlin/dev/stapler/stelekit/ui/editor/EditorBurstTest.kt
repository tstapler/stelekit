// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

// jvmTest-reason: desktop-only (the real screen over real SQLite through the JDBC driver, fed Compose Desktop's keyboard commands)
package dev.stapler.stelekit.ui.editor

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import dev.stapler.stelekit.domain.RawBlock
import dev.stapler.stelekit.ui.screens.FormatAction
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.Rule

/**
 * A command given while keystrokes still wait for the database, as they do on a phone that is loading a graph, acts on
 * the typed text and keeps it.
 */
@OptIn(ExperimentalTestApi::class)
class EditorBurstTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var rig: EditorRig

    @AfterTest
    fun close() = rig.close()

    /** "alpha" is open with "123" typed at its end, and no write has reached the database. */
    private fun typedWhileHeld() {
        rig = EditorRig(rule, "alpha", "beta", "gamma").show()
        rig.tapLine("alpha")
        rig.select(5)
        rig.holdWrites()
        rig.type("123")
    }

    /** Lets the database catch up once the command has acted on what it could see: [writes] writes wait by then. */
    private fun letGo(writes: Int) {
        rig.awaitWaiting(writes)
        rig.release()
    }

    @Test
    fun `typed text is in memory at once and lands`() {
        typedWhileHeld()
        assertEquals(listOf("alpha123", "beta", "gamma"), rig.memory())
        letGo(writes = 3)
        rig.assertSaved("alpha123", "beta", "gamma")
        rig.assertField("alpha123")
    }

    @Test
    fun `leaving the line shows what was typed`() {
        typedWhileHeld()
        rig.leaveEditor()
        rule.onNode(hasText("alpha123")).assertExists()
        rig.tapLine("alpha123")
        rig.assertField("alpha123")
        letGo(writes = 3)
        rig.assertSaved("alpha123", "beta", "gamma")
    }

    @Test
    fun `enter at the end`() {
        typedWhileHeld()
        rig.keys { pressKey(Key.Enter) }
        rig.settle { rig.fieldText() == "" }
        rig.type("new")
        letGo(writes = 7)
        rig.assertSaved("alpha123", "new", "beta", "gamma")
        rig.assertField("new")
    }

    @Test
    fun `enter in the middle`() {
        typedWhileHeld()
        rig.select(6)
        rig.keys { pressKey(Key.Enter) }
        letGo(writes = 4)
        rig.assertSaved("alpha1", "23", "beta", "gamma")
        rig.assertFieldAndCursor("|23")
    }

    @Test
    fun `undo of enter keeps the text typed before it`() {
        typedWhileHeld()
        rig.keys { pressKey(Key.Enter) }
        letGo(writes = 4)
        rig.assertSaved("alpha123", "", "beta", "gamma")
        rule.runOnIdle { rig.manager.undo() }
        rig.assertSaved("alpha123", "beta", "gamma")
    }

    @Test
    fun `backspace joins lines and takes more typing`() {
        rig = EditorRig(rule, "alpha", "beta", "gamma").show()
        rig.tapLine("beta")
        rig.select(4)
        rig.holdWrites()
        rig.type("2")
        rig.select(0)
        rig.keys { pressKey(Key.Backspace) }
        rig.settle { rig.fieldText() == "alphabeta2" }
        rig.assertFieldAndCursor("alpha|beta2")
        rig.type("+")
        letGo(writes = 3)
        rig.assertSaved("alpha+beta2", "gamma")
        rig.assertFieldAndCursor("alpha+|beta2")
    }

    @Test
    fun `backspace on a line that enter has just made`() {
        typedWhileHeld()
        rig.keys { pressKey(Key.Enter) }
        rig.settle { rig.fieldText() == "" }
        rig.keys { pressKey(Key.Backspace) }
        rig.assertFieldAndCursor("alpha123|")
        letGo(writes = 5)
        rig.assertSaved("alpha123", "beta", "gamma")
    }

    @Test
    fun `link from the picker`() {
        typedWhileHeld()
        rig.manager.acceptLinkPickerResult(rig.uuid(0), "alpha", 0..5, null)
        letGo(writes = 4)
        rig.assertSaved("[[alpha]]123", "beta", "gamma")
        rig.assertFieldAndCursor("[[alpha]]|123")
    }

    @Test
    fun `format button`() {
        typedWhileHeld()
        rig.select(0, 5)
        rig.manager.requestFormat(FormatAction.BOLD)
        rig.assertField("**alpha**123")
        letGo(writes = 4)
        rig.assertSaved("**alpha**123", "beta", "gamma")
    }

    @Test
    fun `moving the line`() {
        typedWhileHeld()
        rig.keys { withKeyDown(Key.AltLeft) { pressKey(Key.DirectionDown) } }
        letGo(writes = 4)
        rig.assertSaved("beta", "alpha123", "gamma")
        rig.type("4")
        rig.assertSaved("beta", "alpha1234", "gamma")
    }

    /** The command's refresh reads the database while the typed text is still queued behind it. */
    @Test
    fun `text typed during an indent survives its refresh`() {
        rig = EditorRig(rule, "alpha", "beta", "gamma").show()
        rig.tapLine("beta")
        rig.select(4)
        rig.holdWrites()
        rig.keys { pressKey(Key.Tab) }
        rig.awaitWaiting(1)
        val later = rig.holdAgain()
        rig.type("99")
        rig.release()
        rig.settle { rig.levels() == listOf(0, 1, 0) }
        assertEquals(listOf(0, 1, 0), rig.levels(), "the indent itself shows")
        rig.assertField("beta99")
        assertEquals(listOf("alpha", "beta99", "gamma"), rig.memory())
        later.complete(Unit)
        rig.assertSaved("alpha", "beta99", "gamma")
    }

    /** After a split the database's version is ahead of the editor's, so versions alone would pick the older text. */
    @Test
    fun `text typed during a refresh survives after a split`() {
        rig = EditorRig(rule, "alpha one", "beta").show()
        rig.tapLine("alpha one")
        rule.runOnIdle { rig.manager.splitBlock(rig.uuid(0), 5) }
        rig.assertSaved("alpha", "one", "beta")
        rig.tapLine("alpha")
        rig.select(5)
        rig.holdWrites()
        rig.rewriteElsewhere(1, "beta [[Sync]]")
        val later = rig.holdAgain()
        rig.type("7")
        rig.release()
        rig.settle { rig.memory().last() == "beta [[Sync]]" }
        assertEquals(listOf("alpha7", "one", "beta [[Sync]]"), rig.memory())
        rig.assertField("alpha7")
        later.complete(Unit)
        rig.assertSaved("alpha7", "one", "beta [[Sync]]")
    }

    @Test
    fun `typing right after an image goes in`() {
        typedWhileHeld()
        rig.select(5)
        rig.manager.insertTextAtCursor(rig.uuid(0), " ![](a.png) ")
        rig.assertFieldAndCursor("alpha ![](a.png) |123")
        rig.type("4")
        letGo(writes = 5)
        rig.assertSaved("alpha ![](a.png) 4123", "beta", "gamma")
        rig.assertFieldAndCursor("alpha ![](a.png) 4|123")
    }

    @Test
    fun `typing right after an undo`() {
        typedWhileHeld()
        rule.runOnIdle { rig.manager.undo() }
        rig.assertFieldAndCursor("alpha12|")
        rig.type("4")
        letGo(writes = 5)
        rig.assertSaved("alpha124", "beta", "gamma")
        rig.assertFieldAndCursor("alpha124|")
    }

    @Test
    fun `typing while a paste lands`() {
        rig = EditorRig(rule, "alpha", "beta").show()
        rig.tapLine("alpha")
        rig.select(5)
        rig.holdWrites()
        rig.manager.pasteHtmlBlocks(rig.uuid(0), listOf(RawBlock("one", 0), RawBlock("two", 0)))
        rig.awaitWaiting(1)
        rig.type("12")
        letGo(writes = 3)
        rig.assertSaved("alpha12", "one", "two", "beta")
        rig.assertField("alpha12")
    }

    @Test
    fun `typing in an empty line while a paste lands keeps the line`() {
        rig = EditorRig(rule, "alpha", "beta").show()
        rig.tapLine("alpha")
        rig.select(5)
        rig.keys { pressKey(Key.Enter) }
        rig.assertSaved("alpha", "", "beta")
        rig.assertField("")
        rig.holdWrites()
        rig.manager.pasteHtmlBlocks(rig.manager.editingBlockUuid.value!!, listOf(RawBlock("one", 0)))
        rig.awaitWaiting(1)
        rig.type("12")
        letGo(writes = 3)
        rig.assertSaved("alpha", "12", "one", "beta")
    }

    @Test
    fun `typing while the undo of an indent lands`() {
        rig = EditorRig(rule, "alpha", "beta", "gamma").show()
        rig.tapLine("beta")
        rig.select(4)
        rig.keys { pressKey(Key.Tab) }
        rig.settle { rig.levels() == listOf(0, 1, 0) && rig.manager.canUndo.value }
        rig.holdWrites()
        rule.runOnIdle { rig.manager.undo() }
        rig.awaitWaiting(1)
        rig.type("12")
        letGo(writes = 3)
        rig.settle { rig.levels() == listOf(0, 0, 0) }
        assertEquals(listOf(0, 0, 0), rig.levels())
        rig.assertSaved("alpha", "beta12", "gamma")
        rig.assertField("beta12")
    }

    @Test
    fun `undo steps back in the order things were done`() {
        typedWhileHeld()
        rig.keys { pressKey(Key.Enter) }
        rig.settle { rig.fieldText() == "" }
        rig.type("new")
        rig.keys { pressKey(Key.Enter) }
        rig.settle { rig.memory().size == 5 }
        letGo(writes = 8)
        rig.assertSaved("alpha123", "new", "", "beta", "gamma")
        rule.runOnIdle { rig.manager.undo() }
        rig.assertSaved("alpha123", "new", "beta", "gamma")
        for (left in listOf("ne", "n", "")) {
            rule.runOnIdle { rig.manager.undo() }
            rig.assertSaved("alpha123", left, "beta", "gamma")
        }
        rule.runOnIdle { rig.manager.undo() }
        rig.assertSaved("alpha123", "beta", "gamma")
    }

    @Test
    fun `undo of enter after a join keeps the lines joined`() {
        rig = EditorRig(rule, "alpha", "beta", "gamma").show()
        rig.tapLine("beta")
        rig.holdWrites()
        rig.select(0)
        rig.keys { pressKey(Key.Backspace) }
        rig.assertFieldAndCursor("alpha|beta")
        rig.select(9)
        rig.keys { pressKey(Key.Enter) }
        rig.settle { rig.memory().size == 3 }
        letGo(writes = 2)
        rig.assertSaved("alphabeta", "", "gamma")
        rule.runOnIdle { rig.manager.undo() }
        rig.assertSaved("alphabeta", "gamma")
    }

    @Test
    fun `reading the page again during a join or a split shows neither twice`() {
        typedWhileHeld()
        rig.select(5)
        rig.keys { pressKey(Key.Enter) }
        rig.settle { rig.memory().size == 4 }
        rig.reread()
        assertEquals(listOf("alpha", "123", "beta", "gamma"), rig.memory())
        rig.select(0)
        rig.keys { pressKey(Key.Backspace) }
        rig.settle { rig.memory().size == 3 }
        rig.reread()
        assertEquals(listOf("alpha123", "beta", "gamma"), rig.memory())
        letGo(writes = 5)
        rig.assertSaved("alpha123", "beta", "gamma")
    }

    @Test
    fun `a join the database refuses loses nothing`() {
        rig = EditorRig(rule, "alpha", "beta", "gamma").show()
        rig.tapLine("beta")
        rig.refuseDeletes()
        rig.holdWrites()
        rig.select(0)
        rig.keys { pressKey(Key.Backspace) }
        rig.assertFieldAndCursor("alpha|beta")
        rig.type("+")
        letGo(writes = 2)
        rig.assertSaved("alpha+beta", "beta", "gamma")
    }

    @Test
    fun `lines below a joined line move with it and back`() {
        rig = EditorRig(rule, "alpha", "beta", "gamma", "delta").show()
        rig.tapLine("gamma")
        rig.keys { pressKey(Key.Tab) }
        rig.settle { rig.levels() == listOf(0, 0, 1, 0) }
        rig.leaveEditor()
        rig.tapLine("beta")
        rig.holdWrites()
        rig.select(0)
        rig.keys { pressKey(Key.Backspace) }
        rig.settle { rig.shape() == listOf("0 alphabeta", "1 gamma", "0 delta") }
        assertEquals(listOf("0 alphabeta", "1 gamma", "0 delta"), rig.shape())
        letGo(writes = 1)
        rig.settle { rig.stored().size == 3 }
        assertEquals(listOf("0 alphabeta", "1 gamma", "0 delta"), rig.shape())
        rule.runOnIdle { rig.manager.undo() }
        rig.settle { rig.stored().size == 4 && rig.shape().size == 4 }
        assertEquals(listOf("0 alpha", "0 beta", "1 gamma", "0 delta"), rig.shape())
    }
}

// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

// jvmTest-reason: desktop-only (the real screen over real SQLite through the JDBC driver, fed Compose Desktop's keyboard commands)
package dev.stapler.stelekit.ui.editor

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.text.AnnotatedString
import dev.stapler.stelekit.model.Page
import dev.stapler.stelekit.model.PageUuid
import dev.stapler.stelekit.ui.screens.FormatAction
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.time.Clock
import org.junit.Rule

/** What each key, button and popup does to the text and the cursor, on the real page and down to the file. */
@OptIn(ExperimentalTestApi::class)
class EditorCommandsTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var rig: EditorRig

    /** Shows [lines] and opens the first with its cursor at `|`. */
    private fun open(first: String, vararg rest: String) {
        rig = EditorRig(rule, first.replace("|", ""), *rest).show()
        rig.open(0)
        rig.select(first.indexOf('|'))
    }

    @AfterTest
    fun close() = rig.close()

    // ---- [[ ]] and the other wraps ----

    private fun selectNameAndSpace() {
        open("|see Ada Lovelace now")
        rig.select(4, 17) // "Ada Lovelace ", as a phone selects words
    }

    @Test
    fun `link button leaves the selected space outside`() {
        selectNameAndSpace()
        rig.manager.requestFormat(FormatAction.LINK)
        rig.assertSaved("see [[Ada Lovelace]] now")
        rig.manager.requestFormat(FormatAction.LINK)
        rig.assertSaved("see Ada Lovelace now")
    }

    @Test
    fun `typed bracket leaves the selected space outside`() {
        selectNameAndSpace()
        rig.field.performTextInput("[")
        rig.assertSaved("see [[Ada Lovelace]] now")
    }

    @Test
    fun `bracket key leaves the selected space outside`() {
        selectNameAndSpace()
        rig.keys { pressKey(Key.LeftBracket) }
        rig.assertSaved("see [[Ada Lovelace]] now")
    }

    @Test
    fun `picker leaves the selected space outside`() {
        selectNameAndSpace()
        rig.manager.acceptLinkPickerResult(rig.uuid(0), "Ada Lovelace ", 4..17, null)
        rig.assertFieldAndCursor("see [[Ada Lovelace]]| now")
        rig.assertSaved("see [[Ada Lovelace]] now")
    }

    @Test
    fun `bold leaves the selected space outside and toggles`() {
        open("|one two three")
        rig.select(4, 8)
        rig.manager.requestFormat(FormatAction.BOLD)
        rig.assertSaved("one **two** three")
        rig.manager.requestFormat(FormatAction.BOLD)
        rig.assertSaved("one two three")
    }

    // ---- The [[ and # popup ----

    private fun pages(vararg names: String) {
        val now = Clock.System.now()
        rig.host.pages = names.mapIndexed { i, name -> Page(uuid = PageUuid("page-$i"), name = name, createdAt = now, updatedAt = now) }
    }

    @Test
    fun `enter takes the first page`() {
        open("see|")
        pages("Ada Lovelace", "Adam")
        rig.type(" [[Ada")
        rig.keys { pressKey(Key.Enter) }
        rig.assertFieldAndCursor("see [[Ada Lovelace]]|")
        rig.type("!")
        rig.assertSaved("see [[Ada Lovelace]]!")
    }

    @Test
    fun `tapping a page in the middle of a line`() {
        open("see| now")
        pages("Ada Lovelace", "Adam")
        rig.type(" [[Ada")
        rule.onNodeWithText("Adam").performClick()
        rig.assertFieldAndCursor("see [[Adam]]| now")
        rig.assertSaved("see [[Adam]] now")
    }

    @Test
    fun `enter makes a new page when that is the only choice`() {
        open("see|")
        rig.type(" [[New")
        rig.keys { pressKey(Key.Enter) }
        rig.assertFieldAndCursor("see [[New]]|")
        rig.assertSaved("see [[New]]")
    }

    @Test
    fun `enter after a new tag closes the popup, then makes a line`() {
        open("see|")
        rig.type(" #new")
        rig.keys { pressKey(Key.Enter) }
        rig.keys { pressKey(Key.Enter) }
        rig.assertSaved("see #new", "")
    }

    @Test
    fun `web address with a hash opens no popup`() {
        open("see|")
        rig.type(" https://example.org/a#b")
        rig.keys { pressKey(Key.Enter) }
        rig.assertSaved("see https://example.org/a#b", "")
    }

    // ---- Keys ----

    @Test
    fun `enter inside a code block adds a line of code`() {
        open("```\none|\ntwo\n```", "after")
        rig.keys { pressKey(Key.Enter) }
        rig.assertFieldAndCursor("```\none\n|\ntwo\n```")
        rig.select(rig.fieldText()!!.length)
        rig.keys { pressKey(Key.Enter) }
        rig.settle { rig.memory().size == 3 }
        rig.assertField("")
    }

    @Test
    fun `todo and heading`() {
        open("alpha|")
        rig.manager.requestTodoToggle()
        rig.assertFieldAndCursor("TODO alpha|")
        rig.keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.Enter) } }
        rig.assertFieldAndCursor("DONE alpha|")
        rig.manager.requestFormat(FormatAction.HEADING)
        rig.assertFieldAndCursor("DONE # alpha|")
        rig.assertSaved("DONE # alpha")
    }

    @Test
    fun `up and down`() {
        open("al|pha", "beta")
        rig.keys { pressKey(Key.DirectionDown) }
        rig.assertFieldAndCursor("|beta")
        rig.type("x")
        rig.keys { pressKey(Key.DirectionUp) }
        rig.assertFieldAndCursor("alpha|")
        rig.assertSaved("alpha", "xbeta")
    }

    @Test
    fun `new line at the bottom`() {
        open("alpha|")
        rig.leaveEditor()
        rule.runOnIdle { rig.manager.addBlockToPage(rig.pageUuid) }
        rig.waitForEditing()
        rig.type("beta")
        rig.assertSaved("alpha", "beta")
    }

    /** A keyboard can send two edits before the field is drawn again; the second here puts the first one's text back. */
    @Test
    fun `two edits within one frame`() {
        open("alpha|")
        rig.type("1")
        rig.assertSaved("alpha1")
        rig.select(0) // Compose itself drops an edit equal to the drawn value, cursor included
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread {
            val setText = rig.field.fetchSemanticsNode().config[SemanticsActions.SetText].action!!
            setText(AnnotatedString("alpha12"))
            setText(AnnotatedString("alpha1"))
        }
        rule.mainClock.autoAdvance = true
        rig.assertField("alpha1")
        rig.assertSaved("alpha1")
    }

    /** Some keyboards add a space right behind a pasted link, before the field is drawn with the cleaned one. */
    @Test
    fun `pasted link and a space within one frame`() {
        open("see | now")
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread {
            val setText = rig.field.fetchSemanticsNode().config[SemanticsActions.SetText].action!!
            setText(AnnotatedString("see https://a.com/x?id=7&utm_source=n now"))
            setText(AnnotatedString("see https://a.com/x?id=7&utm_source=n  now"))
        }
        rule.mainClock.autoAdvance = true
        rig.assertField("see https://a.com/x?id=7  now")
        rig.assertSaved("see https://a.com/x?id=7  now")
    }
}

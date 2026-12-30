// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.components

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/** A link pasted into a block loses its tracking parameters; undo still gives back what the block held. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class BlockEditorPasteTest {
    @get:Rule
    val rule = createComposeRule()

    private val tracked = "https://a.com/x?id=7&utm_source=n"
    private var value by mutableStateOf(TextFieldValue(""))
    private val saved = mutableListOf<String>()

    private fun open(initial: TextFieldValue, stripsLinkTracking: Boolean = true) {
        value = initial
        rule.setContent {
            CompositionLocalProvider(LocalStripsLinkTracking provides { stripsLinkTracking }) {
                BlockEditor(
                    textFieldValue = value,
                    onTextFieldValueChange = { value = it },
                    focusRequester = remember { FocusRequester() },
                    isEditing = true,
                    hasFocused = true,
                    onHasFocusedChange = {},
                    blockUuid = "b",
                    autocompleteState = null,
                    onAutocompleteStateChange = {},
                    searchResults = emptyList(),
                    selectedIndex = 0,
                    onSelectedIndexChange = {},
                    localVersion = 0L,
                    onLocalVersionIncrement = { 1L },
                    onContentChange = { text, _ -> saved += text },
                    onStopEditing = {},
                    onNewBlock = {},
                    onSplitBlock = { _, _ -> },
                    onMergeBlock = {},
                    onBackspace = {},
                    onIndent = {},
                    onOutdent = {},
                    onMoveUp = {},
                    onMoveDown = {},
                    onFocusUp = {},
                    onFocusDown = {},
                    modifier = Modifier.testTag("editor"),
                )
            }
        }
        rule.onNodeWithTag("editor").performClick()
        rule.runOnIdle { value = initial }
        rule.waitForIdle()
    }

    private fun press(key: Key, ctrl: Boolean = false) {
        rule.onNodeWithTag("editor").performKeyInput {
            if (ctrl) keyDown(Key.CtrlLeft)
            pressKey(key)
            if (ctrl) keyUp(Key.CtrlLeft)
        }
        rule.waitForIdle()
    }

    @Test
    fun pastedLink_isSavedOnce_withoutTrackingParams_andTheCaretFollowsIt() {
        open(TextFieldValue("see  now", TextRange(4)))

        rule.onNodeWithTag("editor").performTextInput(tracked)
        rule.waitForIdle()

        assertEquals("see https://a.com/x?id=7 now", value.text)
        assertEquals(TextRange("see https://a.com/x?id=7".length), value.selection)
        assertEquals(listOf(value.text), saved)
    }

    @Test
    fun pastedLink_isLeftUntouched_whenTheSettingIsOff() {
        open(TextFieldValue("see  now", TextRange(4)), stripsLinkTracking = false)

        rule.onNodeWithTag("editor").performTextInput(tracked)
        rule.waitForIdle()

        assertEquals("see $tracked now", value.text)
        assertEquals(TextRange("see $tracked".length), value.selection)
    }

    @Test
    fun undoingADeletion_givesBackTheOldLinkUnchanged() {
        open(TextFieldValue(tracked, TextRange(tracked.length)))

        press(Key.Backspace)
        press(Key.Z, ctrl = true)

        assertEquals(tracked, value.text)

        press(Key.A, ctrl = true)
        press(Key.Backspace)
        assertEquals("", value.text)
        press(Key.Z, ctrl = true)

        assertEquals(tracked, value.text)
    }
}

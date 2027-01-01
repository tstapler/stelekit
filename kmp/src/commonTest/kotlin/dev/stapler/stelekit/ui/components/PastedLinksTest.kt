// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.components

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class PastedLinksTest {
    private val url = "https://a.com/x?id=7&utm_source=n"

    @Test
    fun paste_keepsTheCaretBehindThePastedLink() {
        val old = TextFieldValue("see  now", TextRange(4))
        val pasted = TextFieldValue("see $url now", TextRange(4 + url.length))

        val out = withCleanPastedLinks(old, pasted) { true }

        assertEquals("see https://a.com/x?id=7 now", out.text)
        assertEquals(TextRange("see https://a.com/x?id=7".length), out.selection)
    }

    @Test
    fun paste_comesInUntouched_whenTurnedOff() {
        val pasted = TextFieldValue(url, TextRange(url.length))
        assertSame(pasted, withCleanPastedLinks(TextFieldValue(""), pasted) { false })
    }

    @Test
    fun composingText_isLeftToTheKeyboard() {
        val composing = TextFieldValue(url, TextRange(url.length), composition = TextRange(0, url.length))
        assertSame(composing, withCleanPastedLinks(TextFieldValue(""), composing) { true })
    }

    @Test
    fun editWithNothingToClean_isTheSameValue() {
        val typed = TextFieldValue("ab", TextRange(2))
        assertSame(typed, withCleanPastedLinks(TextFieldValue("a", TextRange(1)), typed) { true })
    }
}

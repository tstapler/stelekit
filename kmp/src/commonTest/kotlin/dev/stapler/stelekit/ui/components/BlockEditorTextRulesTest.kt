// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.components

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import dev.stapler.stelekit.ui.screens.SearchResultItem
import kotlin.test.Test
import kotlin.test.assertEquals

class BlockEditorTextRulesTest {
    /** [text] with `|` where the cursor is. */
    private fun insideFence(text: String) = isInsideCodeFence(text.replace("|", ""), text.indexOf('|'))

    @Test
    fun isInsideCodeFence_should_HoldOnlyBetweenAPairOfFences() {
        val inside = listOf(
            "```\n|\n```", "```kotlin|\ncode\n```", "```\ncode|\n```", "```\ncode\n|```", "text\n~~~\n| \n~~~",
            "```\n~~~\n|\n```", "  ```\ncode|\n  ```",
        )
        val outside = listOf(
            "|```\ncode\n```", "```\ncode\n```|", "```\ncode|", "text|", "|", "a `b|` c", "```\na\n```\nbetween|\n```\nb\n```",
        )
        inside.forEach { assertEquals(true, insideFence(it), it) }
        outside.forEach { assertEquals(false, insideFence(it), it) }
    }

    @Test
    fun trimmedRange_should_DropSpacesAtTheEndsOnly() {
        assertEquals(TextRange(4, 11), trimmedRange("see a b c d now", TextRange(3, 12)))
        assertEquals(TextRange(4, 7), trimmedRange("see Ada now", TextRange(8, 3)), "a backwards selection")
        assertEquals(TextRange(1, 3), trimmedRange("a   b", TextRange(1, 3)), "only spaces")
        assertEquals(TextRange(0, 3), trimmedRange("Ada", TextRange(0, 9)), "beyond the end")
    }

    @Test
    fun tagPopup_should_OpenOnlyWhereATagCanStart() {
        fun query(text: String) = detectAutocompleteMatch(TextFieldValue(text, TextRange(text.length)))?.first?.groupValues?.get(1)
        assertEquals("tag", query("#tag"))
        assertEquals("tag", query("see #tag"))
        assertEquals("tag", query("(#tag"))
        assertEquals("", query("line\n#"))
        assertEquals("tag", query("日本語#tag"), "a script without spaces")
        assertEquals("tag", query("[[Ada]]#tag"))
        assertEquals(null, query("https://example.org/a#tag"))
        assertEquals(null, query("https://example.org/#tag"))
        assertEquals(null, query("C#"))
        assertEquals(null, query("##"))
    }

    @Test
    fun defaultAutocompleteIndex_should_AlwaysNameAResult() {
        val create = SearchResultItem.CreatePageItem("new")
        assertEquals(0, defaultAutocompleteIndex(emptyList()))
        assertEquals(0, defaultAutocompleteIndex(listOf(create)))
        assertEquals(1, defaultAutocompleteIndex(listOf(create, create)))
    }
}

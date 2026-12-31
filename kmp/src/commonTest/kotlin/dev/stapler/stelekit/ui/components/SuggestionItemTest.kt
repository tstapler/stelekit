// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.components

import kotlin.test.Test
import kotlin.test.assertEquals

class SuggestionItemTest {
    private val blocks = mutableMapOf("b1" to "Ada met Bob and Ada", "b2" to "Bob")

    private fun item(block: String, name: String, start: Int, text: String = name) =
        SuggestionItem(block, name, start, start + text.length, text)

    private fun List<SuggestionItem>.link(index: Int) =
        linkAt(index, content = { blocks[it] }, write = { uuid, text -> blocks[uuid] = text })

    private val all = listOf(
        item("b1", "Ada", 0), item("b1", "Robert", 8, "Bob"), item("b1", "Ada", 16), item("b2", "Robert", 0, "Bob"),
    )

    @Test
    fun everySuggestionOnALine_should_LinkItsOwnWords_When_TakenInAnyOrder() {
        for (order in listOf(listOf(0, 0, 0, 0), listOf(3, 2, 1, 0), listOf(1, 1, 0, 0))) {
            blocks["b1"] = "Ada met Bob and Ada"
            blocks["b2"] = "Bob"
            val left = order.fold(all) { items, index -> items.link(index) }
            assertEquals(emptyList(), left)
            assertEquals("[[Ada]] met [[Robert]] and [[Ada]]", blocks["b1"], "order $order")
            assertEquals("[[Robert]]", blocks["b2"], "order $order")
        }
    }

    @Test
    fun suggestion_should_BeDroppedWithoutAWrite_When_ItsWordsHaveMoved() {
        blocks["b1"] = "Today Ada met Bob and Ada"
        assertEquals(all.drop(1), all.link(0))
        assertEquals("Today Ada met Bob and Ada", blocks["b1"])
        blocks["b1"] = "A"
        assertEquals(listOf(all[0], all[1], all[3]), all.link(2))
        assertEquals("A", blocks["b1"])
    }
}

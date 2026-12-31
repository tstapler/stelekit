// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.components

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BlockTextSyncTest {
    private fun BlockTextSync.type(text: String): Long = nextVersion().also { onSent(text) }

    @Test
    fun textWrittenElsewhere_should_BeAdopted_When_ItsVersionIsNotNewer() {
        for (version in listOf(0L, 5L, 9L)) {
            val sync = BlockTextSync("met Ada", 5)
            assertTrue(sync.mustAdopt("met [[Ada]]", version, fieldText = "met Ada"), "version $version")
        }
    }

    @Test
    fun ownEdits_should_NotComeBackOverNewerTyping_When_TheyArriveLate() {
        val sync = BlockTextSync("a", 0)
        val first = sync.type("ab")
        val second = sync.type("abc")
        assertFalse(sync.mustAdopt("ab", first, fieldText = "abc"))
        assertFalse(sync.mustAdopt("abc", second, fieldText = "abc"))
    }

    @Test
    fun unmovedBlock_should_NotRevertTheField_When_ItsVersionAloneChanges() {
        val sync = BlockTextSync("a", 0)
        sync.type("ab")
        assertFalse(sync.mustAdopt("a", 7, fieldText = "ab"), "the edit is still on its way")
        assertTrue(sync.nextVersion() > 7, "and the next one is numbered after what was seen")
    }

    @Test
    fun oldOwnText_should_BeAdopted_When_ItComesBackAfterEverythingWasConfirmed() {
        val sync = BlockTextSync("a", 0)
        sync.mustAdopt("ab", sync.type("ab"), fieldText = "ab")
        sync.mustAdopt("abc", sync.type("abc"), fieldText = "abc")
        assertTrue(sync.mustAdopt("ab", 3, fieldText = "abc"), "an undo")
    }

    /** Typing, other writers, and a block that shows only some of its states: once it is all delivered, both agree. */
    @Test
    fun fieldAndBlock_should_Agree_When_EveryWriteHasArrived() {
        repeat(500) { seed ->
            val random = Random(seed)
            var field = "x"
            val sync = BlockTextSync(field, 0)
            val pending = ArrayDeque<Pair<String, Long>>()
            var block = field to 0L
            repeat(30) { step ->
                when (random.nextInt(5)) {
                    0, 1 -> {
                        field = if (random.nextBoolean() || field.length < 2) field + ('a' + random.nextInt(3)) else field.dropLast(1)
                        pending.addLast(field to sync.type(field))
                    }
                    2 -> pending.removeFirstOrNull()?.let { block = it }
                    3 -> block = "other$step" to random.nextLong(0, 40)
                    else -> if (sync.mustAdopt(block.first, block.second, field)) field = block.first
                }
            }
            while (pending.isNotEmpty()) {
                block = pending.removeFirst()
                if (random.nextBoolean() && sync.mustAdopt(block.first, block.second, field)) field = block.first
            }
            if (sync.mustAdopt(block.first, block.second, field)) field = block.first
            assertEquals(block.first, field, "seed $seed")
        }
    }

    @Test
    fun withContent_should_KeepTheSelectionAroundTheSameWords() {
        fun moved(text: String, start: Int, end: Int, content: String) =
            TextFieldValue(text, TextRange(start, end)).withContent(content).selection
        assertEquals(TextRange(2), moved("met Ada today", 2, 2, "met [[Ada]] today"), "before the change")
        assertEquals(TextRange(12, 17), moved("met Ada today", 8, 13, "met [[Ada]] today"), "after it")
        assertEquals(TextRange(3), moved("one two", 5, 5, "one"), "inside a removed part")
        assertEquals(TextRange(7), moved("one two", 4, 4, "one X, two"), "text put in at the cursor")
    }
}

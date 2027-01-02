// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.parsing

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QuoteRunsTest {
    private fun runs(content: String) = splitQuoteRuns(content).map { it.depth to it.text }

    @Test
    fun split_should_KeepContentWhole_When_NothingIsQuoted() {
        for (content in listOf("", "plain", "a > b", "a -> b\nc => d", "1 >\n2")) {
            assertEquals(listOf(0 to content), runs(content))
        }
    }

    @Test
    fun split_should_DropMarks_When_EveryLineIsQuoted() {
        assertEquals(listOf(1 to "one\n\ntwo"), runs("> one\n>\n>two"))
    }

    @Test
    fun split_should_SeparateQuoteFromText_When_BothAreInOneBlock() {
        assertEquals(
            listOf(0 to "[Link](https://example.com)", 1 to "quoted", 0 to "\nafter"),
            runs("[Link](https://example.com)\n> quoted\n\nafter"),
        )
    }

    @Test
    fun split_should_CountMarks_When_QuotesAreNested() {
        val expected = listOf(1 to "a", 2 to "b", 1 to "c")
        assertEquals(expected, runs("> a\n>> b\n> c"))
        assertEquals(expected, runs("> a\n> > b\n> c"))
    }

    @Test
    fun split_should_ContinueQuote_When_NextLineHasNoMark() {
        assertEquals(listOf(1 to "a\nb"), runs("> a\nb"))
        assertEquals(listOf(1 to "a", 0 to "b"), runs("> a\n>\nb"))
    }

    @Test
    fun split_should_LeaveCodeAlone_When_FenceIsOpen() {
        val code = "Shell\n```\n> not a quote\n```"
        assertEquals(listOf(0 to code), runs(code))
        assertEquals(listOf(0 to "$code\nmiddle", 1 to "quote"), runs("$code\nmiddle\n> quote"))
        assertEquals(listOf(1 to "```\n> code\n```\nb"), runs("> ```\n> > code\n> ```\n> b"))
        assertEquals(listOf(1 to "```\ncode", 0 to "after"), runs("> ```\n> code\nafter"))
    }

    @Test
    fun split_should_SeeQuote_When_BackticksAreInlineCode() {
        assertEquals(listOf(0 to "```a```", 1 to "b"), runs("```a```\n> b"))
    }

    @Test
    fun split_should_KeepIndentAfterTheMark_When_LineIsCode() {
        assertEquals(listOf(1 to "fun main() {\n    run()\n}"), runs("> fun main() {\n>     run()\n> }"))
        assertEquals(listOf(0 to "    > four spaces"), runs("    > four spaces"))
    }

    @Test
    fun split_should_TrimBlankEdges_But_KeepAnEmptyQuote() {
        assertEquals(listOf(1 to "a"), runs(">\n> a\n>\n>"))
        assertEquals(listOf(1 to ""), runs(">"))
        assertEquals(listOf(0 to "a", 1 to ""), runs("a\n> \n> "))
    }

    @Test
    fun displayRange_should_BeNull_When_RangeCrossesLinesOrIsNotShown() {
        val content = "a\n> bc\n> de"
        val quote = splitQuoteRuns(content)[1]
        assertEquals(0 until 2, quote.displayRange(4, 6))
        assertEquals(3 until 5, quote.displayRange(9, 11))
        assertNull(quote.displayRange(4, 11))
        assertNull(quote.displayRange(0, 1))
        assertNull(quote.displayRange(2, 3))
    }

    @Test
    fun offsets_should_PointAtTheSameCharacter_When_ContentIsArbitrary() {
        val random = Random(7)
        repeat(3_000) {
            val content = buildString { repeat(random.nextInt(40)) { append("> \n`ab"[random.nextInt(6)]) } }
            val runs = splitQuoteRuns(content)
            assertTrue(runs.isNotEmpty())
            for (run in runs) for ((i, char) in run.text.withIndex()) {
                if (char == '\n') continue
                val source = run.sourceOffset(i)
                assertEquals(char, content[source], "offset $i of ${run.text} in $content")
                assertEquals(i until i + 1, run.displayRange(source, source + 1), "offset $source in $content")
            }
            val shown = runs.sumOf { run -> run.text.count { it == 'a' || it == 'b' } }
            assertEquals(content.count { it == 'a' || it == 'b' }, shown, "text lost in $content")
        }
    }
}

// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.parsing

import dev.stapler.stelekit.parser.MarkdownParser
import dev.stapler.stelekit.parsing.ast.BoldNode
import dev.stapler.stelekit.parsing.ast.InlineNode
import dev.stapler.stelekit.parsing.ast.TextNode
import dev.stapler.stelekit.parsing.ast.UrlLinkNode
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

/**
 * Text that a web page chose can be nothing but openers without an end. Each one scans ahead, and they nest, so the time
 * once grew with the square or a power of the length: thirty characters could stop the app. On the JVM only, because it
 * measures time.
 */
class InlineParserHostileInputTest {

    @Test
    fun parse_should_EndSoon_When_100000CharactersAreOpenersWithoutAnEnd() {
        val openers = listOf(
            "*", "_", "~~", "==", "[", "![", "<", "`", "((", "{{", "#", "#[[", "[a](", "[[", "~{", "^{",
            "*_", "*_~~==", "* ** *** ", "[*", "<[", "[a](x [", "![a](() \"", "_ __ ",
        )
        val random = Random(7)
        val mix = String(CharArray(LENGTH) { "*_~=[]()<>!`#{}a ".random(random) })
        for (text in openers.map { it.repeat(LENGTH / it.length) } + mix) {
            val inline = measureTime { InlineParser(text).parse() }
            val page = measureTime { MarkdownParser().parsePage("- $text") }
            assertTrue(inline < SOON && page < SOON, "${text.take(12)}: inline $inline, page $page")
        }
    }

    @Test
    fun title_should_BeReadAtOnce_When_EveryOpenerIsDifferent() {
        val title = (1..13).joinToString("") { "*".repeat(it) + "_".repeat(it) + "~".repeat(it + 1) }.take(299)
        assertTrue(measureTime { InlineParser(title).parse() } < SOON)
    }

    @Test
    fun parse_should_KeepEveryCharacter_When_ItGivesUpOnMarkup() {
        val text = "<[".repeat(50_000)
        assertEquals(text, InlineParser(text).parse().joinToString("") { (it as TextNode).content })
    }

    @Test
    fun parse_should_StillReadLinks_When_TheTextIsLongAndOrdinary() {
        val sentence = "See **the [docs](https://e.com/a_(b))** and `x < y`, 2 < 3 [sic] #tag. "
        val links = InlineParser(sentence.repeat(1_000)).parse().filterIsInstance<BoldNode>()
        assertEquals(1_000, links.size)
        val last: InlineNode = links.last().children.last()
        assertEquals("https://e.com/a_(b)", assertIs<UrlLinkNode>(last).url)
    }

    private companion object {
        const val LENGTH = 100_000 // WebClipFormatter.MAX_TEXT_CHARS

        /** Each takes well under a second; without the limits it is minutes or never. Room for a busy test machine. */
        val SOON = 15.seconds
    }
}

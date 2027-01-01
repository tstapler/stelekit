// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.capture

import dev.stapler.stelekit.parser.MarkdownParser
import dev.stapler.stelekit.parsing.InlineParser
import dev.stapler.stelekit.parsing.ast.UrlLinkNode
import dev.stapler.stelekit.util.indentContinuationLines
import io.kotest.property.Arb
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.element
import io.kotest.property.arbitrary.int
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WebClipFormatterTest {

    private fun format(kind: WebClipKind, url: String, title: String = "", text: String = ""): String =
        WebClipFormatter.format(WebClip(kind, url, title, text)).fold({ error("refused: ${it.message}") }, { it })

    private fun refusal(kind: WebClipKind, url: String, text: String = ""): String =
        WebClipFormatter.format(WebClip(kind, url, "T", text)).fold({ it.message }, { error("accepted: $it") })

    @Test
    fun page_becomes_a_titled_link() {
        assertEquals("[Kotlin docs](https://kotlinlang.org/docs/)", format(WebClipKind.PAGE, "https://kotlinlang.org/docs/", " Kotlin\n docs "))
    }

    @Test
    fun a_page_without_a_title_shows_its_address() {
        assertEquals("[example.com/a](https://example.com/a?b=1)", format(WebClipKind.PAGE, "https://example.com/a?b=1"))
    }

    @Test
    fun selection_is_quoted_under_the_source_link() {
        assertEquals(
            "[T](https://e.com/)\n> one\n> two\n>\n> three",
            format(WebClipKind.SELECTION, "https://e.com/", "T", "\n one\r\ntwo\n\n\n\nthree\n\n"),
        )
    }

    @Test
    fun a_github_issue_title_adds_no_tag() {
        assertEquals(
            "[feat: clipper · Issue 230 · tstapler/stelekit](https://github.com/tstapler/stelekit/issues/230)",
            format(WebClipKind.PAGE, "https://github.com/tstapler/stelekit/issues/230", "feat: clipper · Issue #230 · tstapler/stelekit"),
        )
        assertEquals("[C# guide](https://e.com/)", format(WebClipKind.PAGE, "https://e.com/", "C# guide"))
    }

    @Test
    fun markup_in_a_title_is_dropped_only_when_it_would_break_the_link() {
        assertEquals("[snake_case & 2 * 3](https://e.com/)", format(WebClipKind.PAGE, "https://e.com/", "snake_case & 2 * 3"))
        assertEquals("[What is *args in Python?](https://e.com/)", format(WebClipKind.PAGE, "https://e.com/", "What is *args in Python?"))
        assertEquals("[What is args in Python?](https://e.com/a*b)", format(WebClipKind.PAGE, "https://e.com/a*b", "What is *args in Python?"))
    }

    @Test
    fun quoted_text_cannot_run_a_query_or_plan_a_date() {
        assertEquals(
            "[T](https://e.com/)\n> { {query (todo later)}} DEADLINE : <2027-01-02> f( (x))",
            format(WebClipKind.SELECTION, "https://e.com/", "T", "{{query (todo later)}} DEADLINE: <2027-01-02> f((x))"),
        )
    }

    @Test
    fun the_address_is_cleaned_before_it_is_encoded() {
        val text = WebClipFormatter.format(
            WebClip(WebClipKind.PAGE, "https://en.wikipedia.org/wiki/Stele_(biology)?utm_source=(x)&a=1", "Stele"),
            cleanUrl = { it.replace("utm_source=(x)&", "") },
        ).getOrNull()
        assertEquals("[Stele](https://en.wikipedia.org/wiki/Stele_%28biology%29?a=1)", text)
    }

    @Test
    fun only_web_addresses_are_accepted() {
        for (url in listOf("javascript:alert(1)", "file:///etc/passwd", "chrome://settings", "data:text/html,x", "", "https:e.com")) {
            assertTrue(refusal(WebClipKind.PAGE, url).startsWith("Only web pages"), url)
        }
    }

    @Test
    fun too_much_or_no_text_is_refused_rather_than_cut() {
        assertTrue("too long" in refusal(WebClipKind.SELECTION, "https://e.com/", "x".repeat(WebClipFormatter.MAX_TEXT_CHARS + 1)))
        assertEquals("No text is selected.", refusal(WebClipKind.SELECTION, "https://e.com/", " \n\u200B\n"))
    }

    /** Built from the pieces that mean something to the parser, so most samples are hostile. */
    private val webText: Arb<String> = arbitrary { rs ->
        val piece = Arb.element(
            "[[", "]]", "[", "]", "((", "))", "{{query (and x)}}", "{{", "}}", "#tag", "#", "- ", "* ", "1. ", "> ", "id:: 1", "a::b",
            "```", "`", "**", "_", "|", "\n", "\n\n", "\r\n", "\t", " ", "word", "é", "\u202E", "\u0000", "](", ")", "<b>", "https://x.y/", "\\", "!", "---", "~~", "==", "^", "$", "<", "*",
            "SCHEDULED: <2026-01-01>", "DEADLINE: <", "SCHEDULED:", "TODO ",
        )
        List(Arb.int(0..12).bind()) { piece.bind() }.joinToString("")
    }

    @Test
    fun whatever_a_page_sends_stays_one_block_with_a_working_source_link() = runTest {
        checkAll(2_000, webText, webText, webText) { title, text, path ->
            val clip = WebClip(WebClipKind.SELECTION, "https://e.com/$path", title, "start $text")
            val block = WebClipFormatter.format(clip).fold({ error(it.message) }, { it })

            val page = "- before\n- ${block.indentContinuationLines("\t")}\n- after"
            val parsed = MarkdownParser().parsePage(page).blocks
            assertEquals(3, parsed.size, page)
            assertEquals(emptyMap(), parsed[1].properties, page)
            assertEquals(emptyList(), parsed[1].children, page)
            assertNull(parsed[1].scheduled, page)
            assertNull(parsed[1].deadline, page)
            // The parser rewrites some markup (`_x_` to `*x*`), so lines are compared by shape, not by character.
            val lines = parsed[1].content.lines()
            assertEquals(block.lines().size, lines.size, page)
            assertTrue(lines.drop(1).all { it.startsWith(">") }, page)

            val link = assertIs<UrlLinkNode>(InlineParser(block.substringBefore('\n')).parse().single(), block)
            assertTrue(link.url.startsWith("https://e.com/"), block)
        }
    }
}

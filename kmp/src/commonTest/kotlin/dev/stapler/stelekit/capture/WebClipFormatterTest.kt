// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.capture

import dev.stapler.stelekit.db.ConflictMarkerDetector
import dev.stapler.stelekit.parser.MarkdownParser
import dev.stapler.stelekit.parsing.InlineParser
import dev.stapler.stelekit.parsing.ast.BlockRefNode
import dev.stapler.stelekit.parsing.ast.BoldNode
import dev.stapler.stelekit.parsing.ast.HighlightNode
import dev.stapler.stelekit.parsing.ast.ImageNode
import dev.stapler.stelekit.parsing.ast.InlineNode
import dev.stapler.stelekit.parsing.ast.ItalicNode
import dev.stapler.stelekit.parsing.ast.StrikeNode
import dev.stapler.stelekit.parsing.ast.SubscriptNode
import dev.stapler.stelekit.parsing.ast.SuperscriptNode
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
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WebClipFormatterTest {

    private fun format(kind: WebClipKind, url: String, title: String = "", text: String = ""): String =
        WebClipFormatter.format(WebClip(kind, url, title, text)).fold({ error("refused: $it") }, { it })

    private fun refusal(kind: WebClipKind, url: String, text: String = ""): WebClipProblem =
        WebClipFormatter.format(WebClip(kind, url, "T", text)).fold({ it }, { error("accepted: $it") })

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
            "[T](https://e.com/)\n> { {query (todo later)}} DEADLINE : `<2027-01-02>` f( (x))",
            format(WebClipKind.SELECTION, "https://e.com/", "T", "{{query (todo later)}} DEADLINE: <2027-01-02> f((x))"),
        )
    }

    @Test
    fun parentheses_in_an_address_do_not_end_the_link() {
        assertEquals("[Stele](https://e.com/Stele_%28biology%29?a=1)", format(WebClipKind.PAGE, "https://e.com/Stele_(biology)?a=1", "Stele"))
    }

    @Test
    fun only_web_addresses_are_accepted() {
        for (url in listOf("javascript:alert(1)", "file:///etc/passwd", "chrome://settings", "data:text/html,x", "", "https:e.com")) {
            assertEquals(WebClipProblem.NOT_A_WEB_PAGE, refusal(WebClipKind.PAGE, url), url)
        }
    }

    @Test
    fun too_much_or_no_text_is_refused_rather_than_cut() {
        val tooLong = "x".repeat(WebClipFormatter.MAX_TEXT_CHARS + 1)
        assertEquals(WebClipProblem.SELECTION_TOO_LONG, refusal(WebClipKind.SELECTION, "https://e.com/", tooLong))
        assertEquals(WebClipProblem.ADDRESS_TOO_LONG, refusal(WebClipKind.PAGE, "https://e.com/$tooLong"))
        assertEquals(WebClipProblem.NO_TEXT, refusal(WebClipKind.SELECTION, "https://e.com/", " \n\u200B\n"))
    }

    private fun quoted(text: String) = format(WebClipKind.SELECTION, "https://e.com/", "T", text).substringAfter('\n')

    @Test
    fun quoted_text_opens_and_loads_nothing_but_web_and_mail_addresses() {
        val inert = mapOf(
            "[invoice](file:///etc/passwd)" to "> [invoice] (file:///etc/passwd)",
            "see <smb://host/share>" to "> see `<smb://host/share>`",
            "[x](//host/share) [y](/p)" to "> [x] (//host/share) [y] (/p)",
            "![x](https://tracker.example/p.gif)" to "> ! [x](https://tracker.example/p.gif)",
            "**[x](javascript:alert(1))**" to "> **[x] (javascript:alert(1))**",
            "a List<String> and 1 < 2 > 1" to "> a List`<String>` and 1 `< 2 >` 1",
        )
        for ((text, expected) in inert) assertEquals(expected, quoted(text))
        for (text in listOf("[docs](https://kotlinlang.org/)", "<https://e.com/>", "[mail](mailto:a@e.com)", "1 < 2", "`List<String>`")) {
            assertEquals("> $text", quoted(text))
        }
    }

    @Test
    fun page_links_and_tags_in_selected_text_stay_live() {
        assertEquals("> see [[Stone]] and #granite", quoted("see [[Stone]] and #granite"))
    }

    @Test
    fun quoted_code_keeps_its_indentation() {
        assertEquals("> fun main() {\n>     println(1)\n>         more\n> }", quoted("fun main() {\n    println(1)\n\t\tmore\n}"))
    }

    @Test
    fun a_cut_title_never_splits_an_emoji() {
        for (length in WebClipFormatter.MAX_TITLE_CHARS - 3..WebClipFormatter.MAX_TITLE_CHARS) {
            val label = format(WebClipKind.PAGE, "https://e.com/", "a".repeat(length) + "\uD83E\uDEA8".repeat(5)).substringBefore("](")
            assertTrue(label.length <= WebClipFormatter.MAX_TITLE_CHARS + 1 && label.endsWith("…"), label)
            assertEquals(label, label.encodeToByteArray().decodeToString())
        }
    }

    /** Java's `^` matches after these, so the app would take the journal for a file with git conflicts and not read it. */
    @Test
    fun every_kind_of_line_break_makes_a_quoted_line() {
        for (lineBreak in "\u2028\u2029\u0085\r") {
            val markers = "a$lineBreak<<<<<<< HEAD$lineBreak>>>>>>> x"
            val block = format(WebClipKind.SELECTION, "https://e.com/$lineBreak", markers, markers)
            assertEquals(4, block.lines().size, block)
            assertTrue(block.none { it in "\u2028\u2029\u0085\r" }, block)
            assertFalse(ConflictMarkerDetector.hasConflictMarkers(block), block)
        }
    }

    @Test
    fun a_line_too_tangled_for_the_parser_keeps_no_link() {
        val tangled = "*a [b ".repeat(80) + "[click](file:///etc/passwd) ![x](https://tracker.example/p.png)"
        // The app parses the whole block, whose limit is that of all its text, and so gets further than with this line.
        val block = quoted(tangled + "\n" + "ordinary words ".repeat(200))
        assertEquals(emptyList(), InlineParser(block).parse().flatMap(::unsafeIn))
    }

    @Test
    fun taking_links_apart_makes_no_block_reference() {
        val id = "656641a0-0000-4000-8000-000000000000"
        val line = quoted("(<$id)) z <<file:///y>>")
        assertEquals(emptyList(), InlineParser(line).parse().filterIsInstance<BlockRefNode>(), line)
    }

    @Test
    fun taking_angles_apart_makes_no_link() {
        for (text in listOf("[click]<file:///etc/passwd) <<smb://h/s>>", "**[[<smb://h/s>]<![<smb://h/s>", "]][[)]<{{SCHEDULED: <2026-01-01>|\\|~{")) {
            val line = quoted(text)
            assertEquals(emptyList(), InlineParser(line).parse().flatMap(::unsafeIn), line)
        }
    }

    @Test
    fun text_that_becomes_a_link_when_the_file_is_read_is_taken_apart() {
        for (text in listOf("[_](file:///etc/passwd)*_#^", "~{[#tag**_](/p)_)){{{^{<", "1. [}}_](/p)]( }*_", "#[[[!))))](/p)!https://x.y/]]https://x.y/")) {
            var shown = quoted(text)
            repeat(3) {
                assertEquals(emptyList(), InlineParser(shown).parse().flatMap(::unsafeIn), shown)
                shown = MarkdownParser().parsePage("- x\n\t$shown").blocks.single().content.removePrefix("x\n")
            }
        }
    }

    /** Built from the pieces that mean something to the parser, so most samples are hostile. */
    private val webText: Arb<String> = arbitrary { rs ->
        val piece = Arb.element(
            "[[", "]]", "[", "]", "((", "))", "{{query (and x)}}", "{{", "}}", "#tag", "#", "- ", "* ", "1. ", "> ", "id:: 1", "a::b",
            "```", "`", "**", "_", "|", "\n", "\n\n", "\r\n", "\t", " ", "word", "é", "\u202E", "\u0000", "](", ")", "<b>", "https://x.y/", "\\", "!", "---", "~~", "==", "^", "$", "<", "*",
            "](/p)", "![", "](file:///etc/passwd)", "<smb://h/s>", "](https://x.y/p.gif)", "~{", "^{", "}",
            "SCHEDULED: <2026-01-01>", "DEADLINE: <", "SCHEDULED:", "TODO ",
        )
        List(Arb.int(0..12).bind()) { piece.bind() }.joinToString("")
    }

    private fun unsafeIn(node: InlineNode): List<InlineNode> = when (node) {
        is ImageNode -> listOf(node)
        is UrlLinkNode -> node.text.flatMap(::unsafeIn) + listOfNotNull(node.takeUnless { Regex("^(https?://|mailto:)").containsMatchIn(it.url) })
        is BoldNode -> node.children.flatMap(::unsafeIn)
        is ItalicNode -> node.children.flatMap(::unsafeIn)
        is StrikeNode -> node.children.flatMap(::unsafeIn)
        is HighlightNode -> node.children.flatMap(::unsafeIn)
        is SubscriptNode -> node.children.flatMap(::unsafeIn)
        is SuperscriptNode -> node.children.flatMap(::unsafeIn)
        else -> emptyList()
    }

    @Test
    fun whatever_a_page_sends_stays_one_block_with_a_working_source_link() = runTest {
        checkAll(2_000, webText, webText, webText) { title, text, path ->
            val clip = WebClip(WebClipKind.SELECTION, "https://e.com/$path", title, "start $text")
            val block = WebClipFormatter.format(clip).fold({ error("$it") }, { it })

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

            // As the app shows it: nothing in the page's text may open or load anything but a web address.
            assertEquals(emptyList(), lines.drop(1).flatMap { InlineParser(it).parse() }.flatMap(::unsafeIn), page)
            val again = MarkdownParser().parsePage("- ${parsed[1].content.indentContinuationLines("\t")}").blocks.single().content
            assertEquals(emptyList(), again.lines().drop(1).flatMap { InlineParser(it).parse() }.flatMap(::unsafeIn), page)

            val link = assertIs<UrlLinkNode>(InlineParser(block.substringBefore('\n')).parse().single(), block)
            assertTrue(link.url.startsWith("https://e.com/"), block)
        }
    }
}

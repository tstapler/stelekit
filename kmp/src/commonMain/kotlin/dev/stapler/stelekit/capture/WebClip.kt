// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.capture

import arrow.core.Either
import arrow.core.left
import arrow.core.right
import dev.stapler.stelekit.parser.MarkdownParser
import dev.stapler.stelekit.parsing.InlineParser
import dev.stapler.stelekit.parsing.ast.BoldNode
import dev.stapler.stelekit.parsing.ast.HighlightNode
import dev.stapler.stelekit.parsing.ast.ImageNode
import dev.stapler.stelekit.parsing.ast.InlineNode
import dev.stapler.stelekit.parsing.ast.ItalicNode
import dev.stapler.stelekit.parsing.ast.StrikeNode
import dev.stapler.stelekit.parsing.ast.SubscriptNode
import dev.stapler.stelekit.parsing.ast.SuperscriptNode
import dev.stapler.stelekit.parsing.ast.UrlLinkNode

enum class WebClipKind { PAGE, LINK, SELECTION }

/** What the browser extension sent. Every field is web content: untrusted text, not yet markdown. */
data class WebClip(val kind: WebClipKind, val url: String, val title: String = "", val text: String = "")

/** Why a [WebClip] can't be saved. */
enum class WebClipProblem { NOT_A_WEB_PAGE, ADDRESS_TOO_LONG, SELECTION_TOO_LONG, NO_TEXT }

/**
 * Turns a [WebClip] into the text of one journal block: `[title](url)`, and for a selection the quoted lines under it.
 *
 * The page chooses the title and the text, so neither may shape the note. A line that reads `- x`, `id:: 1` or a code
 * fence stays a quoted line, because every line of a selection starts with `> `. The source link comes first, since a
 * bullet that itself starts with a multi-line quote loses its text when the page is parsed again.
 */
object WebClipFormatter {
    const val MAX_TEXT_CHARS = 100_000
    const val MAX_URL_CHARS = 8_192
    const val MAX_TITLE_CHARS = 300

    fun format(clip: WebClip): Either<WebClipProblem, String> {
        val scheme = clip.url.substringBefore("://", "").lowercase()
        val problem = when {
            scheme != "http" && scheme != "https" -> WebClipProblem.NOT_A_WEB_PAGE
            clip.url.length > MAX_URL_CHARS -> WebClipProblem.ADDRESS_TOO_LONG
            clip.text.length > MAX_TEXT_CHARS -> WebClipProblem.SELECTION_TOO_LONG
            clip.kind == WebClipKind.SELECTION && quotedLines(clip.text).isEmpty() -> WebClipProblem.NO_TEXT
            else -> null
        }
        if (problem != null) return problem.left()

        val url = linkDestination(clip.url)
        val link = link(linkLabel(clip.title).ifEmpty { linkLabel(readableAddress(url)) }, url)
        if (clip.kind != WebClipKind.SELECTION) return link.right()
        return (listOf(link) + quotedLines(clip.text)).joinToString("\n").right()
    }

    /**
     * A `*`, `==` or the like in the label that meets its pair in the address swallows the link, and the parser has no
     * escapes. Nearly all titles with those characters are fine, so they are only dropped when the link breaks.
     */
    private fun link(label: String, url: String): String {
        val asIs = "[$label]($url)"
        val node = InlineParser(asIs).parse().singleOrNull() as? UrlLinkNode
        if (node?.url == url) return asIs
        val plain = withoutBrackets(label.filterNot { it in EMPHASIS }).trim()
        return "[${plain.ifEmpty { "Link" }}]($url)"
    }

    /**
     * A title as link text. A label holding a bracket, a page link or a macro is not read as a link at all, so those
     * characters are replaced. A `#` that would start a tag is dropped: otherwise every saved GitHub issue would add a
     * page called "230".
     */
    private fun linkLabel(title: String): String {
        val oneLine = printable(title).replace(WHITESPACE, " ").trim()
        val label = withoutBrackets(oneLine.replace(TAG_MARK, "").replace(PLANNED, "$1 :").replace("`", "'"))
        if (label.length <= MAX_TITLE_CHARS) return label
        val cut = label.take(MAX_TITLE_CHARS - 1)
        // Half an emoji is not a character, and a file with one can't be written as it is.
        return cut.dropLast(if (cut.last().isHighSurrogate()) 1 else 0).trimEnd() + "…"
    }

    private fun withoutBrackets(s: String): String = s.replace(OPENERS, "(").replace(CLOSERS, ")")

    /** Percent-encodes what could end or break a markdown link destination. Browsers treat both forms as one address. */
    private fun linkDestination(url: String): String = buildString {
        for (c in printable(url)) {
            if (c <= ' ' || c == '\u007f' || c in DESTINATION_BREAKERS) append('%').append(HEX[c.code shr 4]).append(HEX[c.code and 15])
            else append(c)
        }
    }

    private fun quotedLines(text: String): List<String> {
        val lines = printable(text.replace("\r\n", "\n").replace('\r', '\n')).split('\n')
            .dropWhile { it.isBlank() }.dropLastWhile { it.isBlank() }
        // Selected code means something by its indentation; the rest of the spacing is the page's layout.
        val indents = lines.map { line -> line.takeWhile { it.isWhitespace() }.replace("\t", "    ").length }
        val margin = lines.indices.filter { lines[it].isNotBlank() }.minOfOrNull { indents[it] } ?: 0
        val quoted = mutableListOf<String>()
        for ((i, line) in lines.withIndex()) {
            val indent = (indents[i] - margin).coerceAtMost(MAX_INDENT).takeIf { it > 1 } ?: 0
            if (line.isNotBlank()) quoted += "> " + " ".repeat(indent) + inert(line) else if (quoted.last() != ">") quoted += ">"
        }
        return quoted
    }

    /** A query, an embed, a planned date or a link to a file in someone else's text must not act in the notes. */
    private fun inert(line: String): String =
        withoutUnsafeLinks(line.replace(WHITESPACE, " ").trim().replace(DOUBLED, "$1 ").replace(PLANNED, "$1 :"))

    /**
     * Leaves web and mail links as they are and turns every other link and every picture into the text it was written
     * as: one click must not open a file or a network share, and a picture would be loaded, and its owner told, each time
     * the journal is shown.
     */
    private fun withoutUnsafeLinks(line: String): String {
        if (line.none { it in "<](" } || !isUnsafe(line)) return line
        val asText = line.replace("![", "! [").replace(UNSAFE_DESTINATION, "] (").replace(UNSAFE_ANGLES, "`$0`")
        // Odd mixes of markup can undo that, so what the parser still takes for a link loses its brackets.
        if (!isUnsafe(asText)) return asText
        // The angles first: a `](` can come out of them.
        return asText.replace('<', '(').replace('>', ')').replace("](", "] (").replace(DOUBLED, "$1 ")
    }

    /**
     * Reading a file rewrites some markup (`_x_` to `*x*`), and that can turn text into a link, so the line is also
     * checked as it stands after each of two readings.
     */
    private fun isUnsafe(line: String): Boolean {
        var shown = line
        repeat(READINGS) {
            val parser = InlineParser("> $shown")
            // Where the parser gives up it sees no links, but it gets further with more text around the same line.
            if (parser.parse().any(::isUnsafe) || parser.gaveUp) return true
            val read = MarkdownParser().parsePage("- x\n\t> $shown").blocks.singleOrNull()?.content?.removePrefix("x\n> ")
            if (read == shown) return false
            shown = read ?: return true
        }
        return InlineParser("> $shown").parse().any(::isUnsafe)
    }

    private fun isUnsafe(node: InlineNode): Boolean = when (node) {
        is ImageNode -> true
        is UrlLinkNode -> SAFE_LINKS.none { node.url.startsWith(it, ignoreCase = true) } || node.text.any(::isUnsafe)
        is BoldNode -> node.children.any(::isUnsafe)
        is ItalicNode -> node.children.any(::isUnsafe)
        is StrikeNode -> node.children.any(::isUnsafe)
        is HighlightNode -> node.children.any(::isUnsafe)
        is SubscriptNode -> node.children.any(::isUnsafe)
        is SuperscriptNode -> node.children.any(::isUnsafe)
        else -> false
    }

    private fun readableAddress(url: String): String = url.substringAfter("://").substringBefore('?').trimEnd('/')

    /** Drops control characters and the invisible marks that reorder text on screen. Every kind of line break is `\n` after. */
    private fun printable(s: String): String = s.replace(OTHER_LINE_BREAKS, "\n")
        .filterNot { (it < ' ' && it != '\t' && it != '\n') || it in INVISIBLE }

    private val OTHER_LINE_BREAKS = Regex("[\\u0085\\u2028\\u2029]")
    private val WHITESPACE = Regex("[\\s\\u00A0]+")
    private val OPENERS = Regex("[\\[({]{2,}|[\\[{]")
    private val CLOSERS = Regex("[])}]{2,}|[]}]")
    private val TAG_MARK = Regex("#(?=\\S)")
    private val DOUBLED = Regex("([{(])(?=\\1)")
    private val PLANNED = Regex("(SCHEDULED|DEADLINE):(?=\\s*<)")
    private val SAFE_LINKS = listOf("https://", "http://", "mailto:")
    private val UNSAFE_DESTINATION = Regex("]\\((?!https?://|mailto:)", RegexOption.IGNORE_CASE)
    private val UNSAFE_ANGLES = Regex("<(?!https?://|mailto:)[^<>`]*>", RegexOption.IGNORE_CASE)
    private const val READINGS = 2
    private const val MAX_INDENT = 40
    private const val EMPHASIS = "*_~=^$<>!|\\#"
    private const val DESTINATION_BREAKERS = "()<>[]{}\"`\\|^"
    private const val HEX = "0123456789ABCDEF"
    private val INVISIBLE: Set<Char> =
        (('\u007f'..'\u009f') + ('\u202A'..'\u202E') + ('\u2066'..'\u2069') + listOf('\u061C', '\u200B', '\u200E', '\u200F', '\uFEFF')).toSet()
}

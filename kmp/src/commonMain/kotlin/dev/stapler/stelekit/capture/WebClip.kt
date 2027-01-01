// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.capture

import arrow.core.Either
import arrow.core.left
import arrow.core.right
import dev.stapler.stelekit.error.DomainError
import dev.stapler.stelekit.parsing.InlineParser
import dev.stapler.stelekit.parsing.ast.UrlLinkNode

enum class WebClipKind { PAGE, LINK, SELECTION }

/** What the browser extension sent. Every field is web content: untrusted text, not yet markdown. */
data class WebClip(val kind: WebClipKind, val url: String, val title: String = "", val text: String = "")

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

    /** [cleanUrl] strips tracking parameters when that setting is on; it sees the address as the browser sent it. */
    fun format(clip: WebClip, cleanUrl: (String) -> String = { it }): Either<DomainError.ValidationError, String> {
        val scheme = clip.url.substringBefore("://", "").lowercase()
        val problem = when {
            scheme != "http" && scheme != "https" -> "Only web pages can be saved, not ${scheme.ifEmpty { "this address" }}."
            clip.url.length > MAX_URL_CHARS -> "The address is too long to save."
            clip.text.length > MAX_TEXT_CHARS -> "The selection is too long to save (over $MAX_TEXT_CHARS characters)."
            clip.kind == WebClipKind.SELECTION && quotedLines(clip.text).isEmpty() -> "No text is selected."
            else -> null
        }
        if (problem != null) return DomainError.ValidationError.ConstraintViolation(problem).left()

        val url = linkDestination(cleanUrl(clip.url))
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
        return if (label.length <= MAX_TITLE_CHARS) label else label.take(MAX_TITLE_CHARS - 1).trimEnd() + "…"
    }

    private fun withoutBrackets(s: String): String = s.replace(OPENERS, "(").replace(CLOSERS, ")")

    /** Percent-encodes what could end or break a markdown link destination. Browsers treat both forms as one address. */
    private fun linkDestination(url: String): String = buildString {
        for (c in url) {
            if (c <= ' ' || c == '\u007f' || c in DESTINATION_BREAKERS) append('%').append(HEX[c.code shr 4]).append(HEX[c.code and 15])
            else append(c)
        }
    }

    private fun quotedLines(text: String): List<String> {
        val lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n').map { line ->
            // A query, an embed or a planned date in someone else's text must not act in the notes.
            printable(line).replace(WHITESPACE, " ").trim().replace(DOUBLED, "$1 ").replace(PLANNED, "$1 :")
        }
        val quoted = mutableListOf<String>()
        for (line in lines.dropWhile { it.isEmpty() }.dropLastWhile { it.isEmpty() }) {
            if (line.isNotEmpty()) quoted += "> $line" else if (quoted.last() != ">") quoted += ">"
        }
        return quoted
    }

    private fun readableAddress(url: String): String = url.substringAfter("://").substringBefore('?').trimEnd('/')

    /** Drops control characters and the invisible marks that reorder text on screen; keeps line breaks out of it. */
    private fun printable(s: String): String = s.filterNot { (it < ' ' && it != '\t' && it != '\n') || it in INVISIBLE }

    private val WHITESPACE = Regex("[\\s\\u00A0]+")
    private val OPENERS = Regex("[\\[({]{2,}|[\\[{]")
    private val CLOSERS = Regex("[])}]{2,}|[]}]")
    private val TAG_MARK = Regex("#(?=\\S)")
    private val DOUBLED = Regex("([{(])(?=\\1)")
    private val PLANNED = Regex("(SCHEDULED|DEADLINE):(?=\\s*<)")
    private const val EMPHASIS = "*_~=^$<>!|\\#"
    private const val DESTINATION_BREAKERS = "()<>[]{}\"`\\|^"
    private const val HEX = "0123456789ABCDEF"
    private val INVISIBLE: Set<Char> =
        (('\u202A'..'\u202E') + ('\u2066'..'\u2069') + listOf('\u007f', '\u200B', '\u200E', '\u200F', '\uFEFF')).toSet()
}

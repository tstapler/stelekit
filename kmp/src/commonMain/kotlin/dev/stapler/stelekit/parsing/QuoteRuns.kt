// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.parsing

/**
 * A stretch of a block's lines at one quote [depth] (0 is ordinary text), with the `>` marks taken out of [text].
 *
 * [sourceOffset] and [displayRange] translate between [text] and the block's own content, which view
 * annotations need because edits are made in the content.
 */
class QuoteRun internal constructor(val depth: Int, content: String, private val lines: List<QuoteLine>) {
    val text: String = lines.joinToString("\n") { content.substring(it.start, it.end) }

    /** Where each line starts in [text]. */
    private val lineStarts: List<Int> = lines.runningFold(0) { at, line -> at + (line.end - line.start) + 1 }.dropLast(1)

    /** The content offset of the character at [displayOffset] in [text]. */
    fun sourceOffset(displayOffset: Int): Int {
        val line = lineStarts.indexOfLast { it <= displayOffset }.coerceAtLeast(0)
        return lines[line].start + (displayOffset - lineStarts[line])
    }

    /** The part of [text] that content offsets [start] until [end] show as, or null unless they lie in one line of it. */
    fun displayRange(start: Int, end: Int): IntRange? {
        val line = lines.indexOfFirst { start >= it.start && end <= it.end }
        if (line < 0) return null
        val shift = lineStarts[line] - lines[line].start
        return start + shift until end + shift
    }
}

/** One line of a block: its quote depth and the content range left after its `>` marks. */
internal data class QuoteLine(val depth: Int, val start: Int, val end: Int)

/** An open code fence; its lines are code, so a `>` in them is no quote mark. */
private class Fence(val mark: Char, val length: Int, val depth: Int) {
    fun isClosedBy(line: String): Boolean {
        val trimmed = line.trim()
        return trimmed.length >= length && trimmed.all { it == mark }
    }
}

private const val MAX_MARK_INDENT = 3
private const val MIN_FENCE_LENGTH = 3

/**
 * Splits a block's [content] into quoted and ordinary stretches, in order.
 *
 * CommonMark's rules, with two exceptions noted here: each marked line's depth is the number of its
 * marks, and only a blank line or a code fence ends a quote whose next line has no mark. Until then such
 * a line belongs to the quote, which is also what Shift+Enter in the editor writes. Blank lines at either
 * end of a quote are dropped.
 */
fun splitQuoteRuns(content: String): List<QuoteRun> {
    val lines = if ('>' in content) quoteLines(content) else emptyList()
    if (lines.none { it.depth > 0 }) return listOf(QuoteRun(0, content, listOf(QuoteLine(0, 0, content.length))))
    return lines.chunkedBy { a, b -> (a.depth > 0) == (b.depth > 0) }
        .flatMap { group -> if (group.first().depth > 0) group.trimBlankLines(content) else group }
        .chunkedBy { a, b -> a.depth == b.depth }
        .map { QuoteRun(it.first().depth, content, it) }
}

private fun quoteLines(content: String): List<QuoteLine> {
    val lines = mutableListOf<QuoteLine>()
    var fence: Fence? = null
    var continuedDepth = 0 // the quote an unmarked line would continue
    var lineStart = 0
    while (lineStart <= content.length) {
        val lineEnd = content.indexOf('\n', lineStart).let { if (it < 0) content.length else it }
        val open = fence
        val code = open?.let { stripMarks(content, lineStart, lineEnd, it.depth) }?.takeIf { it.depth == open.depth }
        if (open != null && code != null) {
            if (open.isClosedBy(content.substring(code.start, code.end))) fence = null
            lines += code
        } else {
            val marked = stripMarks(content, lineStart, lineEnd, Int.MAX_VALUE)
            val body = content.substring(marked.start, marked.end)
            fence = openedFence(body, marked.depth)
            val continues = marked.depth == 0 && body.isNotBlank() && fence == null
            val line = if (continues) marked.copy(depth = continuedDepth) else marked
            continuedDepth = if (body.isBlank() || fence != null) 0 else line.depth
            lines += line
        }
        lineStart = lineEnd + 1
    }
    return lines
}

/** Takes up to [maxDepth] quote marks, each indented by at most three spaces and followed by one optional space. */
private fun stripMarks(content: String, lineStart: Int, lineEnd: Int, maxDepth: Int): QuoteLine {
    var depth = 0
    var start = lineStart
    while (depth < maxDepth) {
        var at = start
        while (at < lineEnd && at - start < MAX_MARK_INDENT && content[at] == ' ') at++
        if (at >= lineEnd || content[at] != '>') break
        at++
        if (at < lineEnd && (content[at] == ' ' || content[at] == '\t')) at++
        start = at
        depth++
    }
    return QuoteLine(depth, start, lineEnd)
}

private fun openedFence(line: String, depth: Int): Fence? {
    val body = line.trimStart()
    val mark = body.firstOrNull()?.takeIf { it == '`' || it == '~' } ?: return null
    val length = body.takeWhile { it == mark }.length
    // "```code```" on one line is inline code.
    val isInline = mark == '`' && mark in body.substring(length)
    return if (length < MIN_FENCE_LENGTH || isInline) null else Fence(mark, length, depth)
}

/** Drops blank lines from both ends, keeping the first line when all are blank. */
private fun List<QuoteLine>.trimBlankLines(content: String): List<QuoteLine> {
    fun isBlank(line: QuoteLine) = content.substring(line.start, line.end).isBlank()
    return dropWhile(::isBlank).dropLastWhile(::isBlank).ifEmpty { take(1) }
}

/** Splits into the longest stretches whose neighbours are all [together]. */
private inline fun <T> List<T>.chunkedBy(together: (T, T) -> Boolean): List<List<T>> {
    val chunks = mutableListOf<MutableList<T>>()
    for (item in this) {
        val current = chunks.lastOrNull()
        if (current != null && together(current.last(), item)) current += item else chunks += mutableListOf(item)
    }
    return chunks
}

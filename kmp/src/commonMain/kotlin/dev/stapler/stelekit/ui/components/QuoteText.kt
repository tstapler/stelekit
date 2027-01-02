// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.times
import dev.stapler.stelekit.parsing.QuoteRun

/** Annotation on a quoted stretch of a block's text; the value is its depth. */
internal const val QUOTE_TAG = "QUOTE"

/** Annotation on the space that stands for the line break between a quote and its neighbour. */
private const val QUOTE_BREAK_TAG = "QUOTE_BREAK"

private val QUOTE_BAR_WIDTH = 3.dp

/** The bar and the gap after it, per quote level. */
internal val QUOTE_INDENT = 11.dp

/** Deeper levels are drawn at this one, so that a long mail thread keeps room for its text on a phone. */
private const val MAX_QUOTE_LEVELS = 6

private const val QUOTE_TEXT_ALPHA = 0.85f

/**
 * Appends [runs] as one text, quotes indented by [indent] per level. A block stays a single text node, so
 * taps, selection and screen readers treat a quote like the rest of the block.
 */
internal fun AnnotatedString.Builder.appendQuoteRuns(
    runs: List<QuoteRun>,
    indent: TextUnit,
    textColor: Color,
    appendRun: AnnotatedString.Builder.(QuoteRun) -> Unit,
) {
    runs.forEachIndexed { index, run ->
        val level = run.depth.coerceAtMost(MAX_QUOTE_LEVELS)
        val start = length
        val paragraph = if (level > 0) ParagraphStyle(textIndent = TextIndent(level * indent, level * indent)) else ParagraphStyle()
        val span = when {
            level > 0 && textColor != Color.Unspecified -> SpanStyle(color = textColor.copy(alpha = textColor.alpha * QUOTE_TEXT_ALPHA))
            else -> SpanStyle()
        }
        withStyle(paragraph) {
            withStyle(span) { appendRun(run) }
            // Each run is a paragraph, which breaks the line by itself: a newline here would add an empty one.
            if (index < runs.lastIndex) {
                addStringAnnotation(QUOTE_BREAK_TAG, "", length, length + 1)
                append(' ')
            } else if (length == start) {
                append(' ') // an empty paragraph has no height
            }
        }
        if (level > 0) addStringAnnotation(QUOTE_TAG, level.toString(), start, length)
    }
}

/** The text as it reads, with line breaks around quotes. Offsets are those of [AnnotatedString.text]. */
internal fun AnnotatedString.textWithQuoteBreaks(): String {
    val breaks = getStringAnnotations(QUOTE_BREAK_TAG, 0, length)
    if (breaks.isEmpty()) return text
    return text.toCharArray().also { chars -> breaks.forEach { chars[it.start] = '\n' } }.concatToString()
}

/** Draws a bar beside each level of the quotes in [text], as tall as the lines it covers. */
internal fun Modifier.quoteBars(text: AnnotatedString, color: Color, layout: () -> TextLayoutResult?): Modifier {
    val quotes = text.getStringAnnotations(QUOTE_TAG, 0, text.length)
    if (quotes.isEmpty()) return this
    val bars = (1..quotes.maxOf { it.item.toInt() }).flatMap { level ->
        quotes.filter { it.item.toInt() >= level }
            .fold(emptyList<IntRange>()) { joined, quote ->
                val last = joined.lastOrNull()
                if (last != null && last.last + 1 == quote.start) joined.dropLast(1) + listOf(last.first until quote.end)
                else joined + listOf(quote.start until quote.end)
            }
            .map { level to it }
    }
    return drawBehind {
        val result = layout()?.takeIf { it.layoutInput.text.length == text.length } ?: return@drawBehind
        val width = QUOTE_BAR_WIDTH.toPx()
        for ((level, range) in bars) {
            val inset = (level - 1) * QUOTE_INDENT.toPx()
            val left = if (layoutDirection == LayoutDirection.Ltr) inset else size.width - inset - width
            val top = result.getLineTop(result.getLineForOffset(range.first))
            val bottom = result.getLineBottom(result.getLineForOffset(range.last))
            drawRect(color, Offset(left, top), Size(width, bottom - top))
        }
    }
}

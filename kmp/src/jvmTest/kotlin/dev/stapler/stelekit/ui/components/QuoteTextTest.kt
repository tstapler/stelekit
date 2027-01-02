// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

// jvmTest-reason: pixels
package dev.stapler.stelekit.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.stapler.stelekit.ui.theme.DeepPatina
import dev.stapler.stelekit.ui.theme.StelekitTheme
import dev.stapler.stelekit.ui.theme.StelekitThemeMode
import org.junit.Rule
import org.junit.Test
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val TAG = "block"
private const val WIDTH = 300

/** Quotes inside a block's text, in the unbounded height a page gives its rows. */
class QuoteTextTest {
    @get:Rule
    val rule = createComposeRule()

    private var edits = 0
    private val opened = mutableListOf<String>()

    private fun show(
        content: String,
        fontScale: Float = 1f,
        direction: LayoutDirection = LayoutDirection.Ltr,
        refs: Map<String, String> = emptyMap(),
    ) {
        val uriHandler = object : UriHandler {
            override fun openUri(uri: String) { opened += uri }
        }
        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f, fontScale),
                LocalLayoutDirection provides direction,
                LocalUriHandler provides uriHandler,
            ) {
                StelekitTheme(StelekitThemeMode.LIGHT) {
                    Box(Modifier.verticalScroll(rememberScrollState())) {
                        BlockViewer(
                            content = content,
                            textColor = Color.Black,
                            linkColor = Color.Black,
                            resolvedRefs = refs,
                            onLinkClick = {},
                            onStartEditing = { edits++ },
                            modifier = Modifier.width(WIDTH.dp).background(Color.White).testTag(TAG),
                        )
                    }
                }
            }
        }
    }

    private fun layout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        rule.onNodeWithTag(TAG).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        return results.single()
    }

    /** Runs of bar colour down pixel column [x]. */
    private fun barsAt(x: Int): List<IntRange> {
        val pixels = rule.onNodeWithTag(TAG).captureToImage().toPixelMap()
        fun isBar(y: Int): Boolean {
            val c = pixels[x, y]
            return abs(c.red - DeepPatina.red) + abs(c.green - DeepPatina.green) + abs(c.blue - DeepPatina.blue) < 0.05f
        }
        val bars = mutableListOf<IntRange>()
        for (y in 0 until pixels.height) {
            if (!isBar(y)) continue
            val last = bars.lastOrNull()
            if (last != null && last.last == y - 1) bars[bars.lastIndex] = last.first..y else bars += y..y
        }
        return bars
    }

    /** Asserts one bar at [x], from line [first] to line [last]. */
    private fun assertBar(x: Int, first: Int, last: Int) {
        val bar = barsAt(x).single()
        val layout = layout()
        val padding = (rule.onNodeWithTag(TAG).captureToImage().height - layout.size.height) / 2f
        val top = padding + layout.getLineTop(first)
        val bottom = padding + layout.getLineBottom(last)
        assertTrue(abs(bar.first - top) <= 1f && abs(bar.last + 1 - bottom) <= 1f, "bar $bar, lines $top to $bottom")
    }

    @Test
    fun bar_should_BeAsTallAsTheQuote_When_OneLine() {
        show("> one")
        assertBar(x = 1, first = 0, last = 0)
    }

    @Test
    fun bar_should_BeAsTallAsTheQuote_When_LinesWrapAtLargeFont() {
        show("> one\n>\n> a line that is long enough to wrap on a narrow phone", fontScale = 2f)
        assertTrue(layout().lineCount > 3)
        assertBar(x = 1, first = 0, last = layout().lineCount - 1)
    }

    @Test
    fun bar_should_CoverOnlyTheQuote_When_TextStandsAroundIt() {
        show("before\n> one\n> two\n\nafter")
        assertEquals(5, layout().lineCount, "a quote must not add empty lines")
        assertBar(x = 1, first = 1, last = 2)
    }

    @Test
    fun bars_should_StandSideBySide_When_QuotesAreNested() {
        show("> one\n> > two\n> three")
        assertBar(x = 1, first = 0, last = 2)
        assertBar(x = 12, first = 1, last = 1)
    }

    @Test
    fun bar_should_StandOnTheRight_When_RightToLeft() {
        show("> one", direction = LayoutDirection.Rtl)
        assertBar(x = WIDTH - 2, first = 0, last = 0)
        assertTrue(barsAt(1).isEmpty())
    }

    @Test
    fun quotedLines_should_StartAfterTheBar_When_TheyWrap() {
        show("> a line that is long enough to wrap in a narrow column of text")
        val layout = layout()
        assertTrue(layout.lineCount > 1)
        for (line in 0 until layout.lineCount) assertEquals(11f, layout.getLineLeft(line), 1f)
    }

    @Test
    fun webLinkInQuote_should_Open_When_Tapped() {
        show("> [site](https://example.com)")
        rule.onNodeWithTag(TAG).performTouchInput { click(Offset(18f, centerY)) }
        rule.runOnIdle { assertEquals(listOf("https://example.com"), opened) }
    }

    @Test
    fun blockRefInQuote_should_ShowItsText_When_Resolved() {
        show("> see ((abc))", refs = mapOf("abc" to "the other block"))
        assertEquals("see the other block", layout().layoutInput.text.text)
    }

    @Test
    fun bar_should_StartEditing_When_Tapped() {
        show("> one\n> two")
        rule.onNodeWithTag(TAG).performTouchInput { click(Offset(1f, centerY)) }
        rule.runOnIdle { assertEquals(1, edits) }
    }

    @Test
    fun copiedText_should_BreakLinesAroundTheQuote() {
        show("before\n> one\n> two\n\nafter")
        assertEquals("before\none\ntwo\n\nafter", layout().layoutInput.text.textWithQuoteBreaks())
    }
}

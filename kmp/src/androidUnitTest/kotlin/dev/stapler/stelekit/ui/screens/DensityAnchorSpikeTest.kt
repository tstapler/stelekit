// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val DENSITY = 3f
private const val DENSE = 32
private const val RELAXED = 48
private const val FRAMES = 4

/**
 * Story 0.3.1 spike: can one block's text stay put while row heights change inside the single
 * `LazyColumn` item that `PageView` uses? Rows are plain boxes, text at the top. The result is
 * recorded in ADR-003; `DensityAnchor` replaces the mechanism written out here.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], qualifiers = "w360dp-h780dp-xxhdpi")
class DensityAnchorSpikeTest {
    @get:Rule
    val rule = createComposeRule()

    private var heights by mutableStateOf<Map<Int, Int>>(emptyMap())
    private var allRows by mutableIntStateOf(DENSE)
    private var frame by mutableIntStateOf(0)
    private val listState = LazyListState()
    private val coords = mutableMapOf<Int, LayoutCoordinates>()

    private var anchor = 0
    private var pinnedY: Float? = null
    private var compensate = true

    /** The anchor's y in dp in every frame that was drawn. */
    private val drawn = mutableListOf<Float>()

    private lateinit var view: View

    /** Runs the view's own measure, layout and draw pass, as a device frame would. */
    private fun draw() = rule.runOnUiThread {
        view.draw(Canvas(Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)))
    }

    private fun y(row: Int): Float = coords.getValue(row).positionInRoot().y / DENSITY

    private fun rowModifier(row: Int): Modifier = Modifier.onGloballyPositioned {
        coords[row] = it
        // The mechanism under test: after layout and before draw, scroll by however far the anchor moved.
        val pinned = pinnedY
        if (compensate && pinned != null && row == anchor) {
            val moved = it.positionInRoot().y - pinned
            if (abs(moved) >= 1f) listState.dispatchRawDelta(moved)
        }
    }

    @Composable
    private fun Row(row: Int) {
        Box(rowModifier(row).fillMaxWidth().height((heights[row] ?: allRows).dp)) {
            Text("b$row", Modifier.padding(top = 4.dp))
        }
    }

    private fun mount(rowCount: Int = 100, lazyPerRow: Boolean = false) {
        rule.setContent {
            view = LocalView.current
            Box(
                Modifier.drawWithContent {
                    frame // read so that every step redraws
                    coords[anchor]?.takeIf { it.isAttached }?.let { drawn += it.positionInRoot().y / DENSITY }
                    drawContent()
                },
            ) {
                LazyColumn(state = listState) {
                    if (lazyPerRow) {
                        items(rowCount, key = { it }) { Row(it + 1) }
                    } else {
                        item { Column { for (row in 1..rowCount) Row(row) } }
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun scrollBy(dp: Float) {
        runBlocking { rule.runOnIdle { listState.dispatchRawDelta(dp * DENSITY) } }
        rule.waitForIdle()
    }

    /** Applies [change] while holding [row] where it is; returns every drawn y of that row afterwards. */
    private fun holding(row: Int, change: () -> Unit): Pair<Float, List<Float>> {
        anchor = row
        val before = y(row)
        // Step the clock by hand and draw after every frame, so no intermediate frame goes unseen.
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread {
            drawn.clear()
            pinnedY = if (compensate) before * DENSITY else null
            change()
            frame++
        }
        repeat(FRAMES) {
            rule.mainClock.advanceTimeByFrame()
            draw()
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        pinnedY = null
        return before to drawn.toList()
    }

    private fun report(name: String, before: Float, row: Int, frames: List<Float>): Int {
        val wrong = frames.count { abs(it - before) > 1f }
        println("SPIKE $name: before=$before after=${y(row)} drawnFrames=${frames.size} framesElsewhere=$wrong")
        assertTrue(frames.isNotEmpty(), "$name: nothing was drawn, so no frame count is meaningful")
        return wrong
    }

    private fun scrollRow40To300() {
        scrollBy(y(40) - 300f)
        assertEquals(300f, y(40), 1f)
    }

    @Test
    fun pageWideRowChange_should_KeepB40At300_When_CompensatedAfterLayout() {
        mount()
        scrollRow40To300()

        val (grow, growFrames) = holding(40) { allRows = DENSE + 4 }
        assertEquals(0, report("page-wide grow", grow, 40, growFrames))
        assertEquals(grow, y(40), 1f)
        val (shrink, shrinkFrames) = holding(40) { allRows = DENSE }
        assertEquals(0, report("page-wide shrink", shrink, 40, shrinkFrames))
        assertEquals(shrink, y(40), 1f)
    }

    @Test
    fun pageWideRowChange_should_MoveB40_When_NotCompensated() {
        compensate = false
        mount()
        scrollRow40To300()

        val (before, frames) = holding(40) { allRows = DENSE + 4 }
        assertTrue(report("page-wide grow, no compensation", before, 40, frames) > 0)
    }

    @Test
    fun pageWideRowChange_should_MoveB40_When_EachBlockIsALazyItemOnly() {
        compensate = false
        mount(lazyPerRow = true)
        scrollBy(39 * DENSE - 300f)
        assertEquals(300f, y(40), 1f)

        val (before, frames) = holding(40) { allRows = DENSE + 4 }
        assertTrue(report("lazy item per block", before, 40, frames) > 0)
    }

    @Test
    fun focusMoveDown_should_LeaveB12Unmoved_When_OffsetZeroAndB5Held() {
        heights = mapOf(5 to RELAXED)
        mount()

        val (before, frames) = holding(12) { heights = mapOf(5 to RELAXED, 12 to RELAXED) }

        assertEquals(0, report("offset 0, b5 held", before, 12, frames))
        assertEquals(before, y(12), 1f)
    }

    @Test
    fun focusMoveDown_should_MoveB12_When_OffsetZeroAndB5Released() {
        heights = mapOf(5 to RELAXED)
        mount()

        val (before, frames) = holding(12) { heights = mapOf(12 to RELAXED) }

        assertTrue(report("offset 0, b5 released", before, 12, frames) > 0)
        assertEquals(before - (RELAXED - DENSE), y(12), 1f)
    }

    @Test
    fun focusMoveDown_should_LeaveB12Unmoved_When_OffsetExceedsDelta() {
        heights = mapOf(5 to RELAXED)
        mount()
        scrollBy(100f)

        val (before, frames) = holding(12) { heights = mapOf(12 to RELAXED) }

        assertEquals(0, report("offset 100, b5 released", before, 12, frames))
        assertEquals(before, y(12), 1f)
    }

    @Test
    fun twoFocusMovesThenBlur_should_RecordEveryPosition() {
        mount()
        scrollBy(100f)
        val start = listOf(y(8), y(12), y(16))

        for ((row, next) in listOf(8 to mapOf(8 to RELAXED), 12 to mapOf(12 to RELAXED), 16 to mapOf(16 to RELAXED))) {
            val (before, frames) = holding(row) { heights = next }
            assertEquals(0, report("focus b$row", before, row, frames))
        }
        val focused = listOf(y(8), y(12), y(16))
        val (before, frames) = holding(16) { heights = emptyMap() }
        report("blur", before, 16, frames)
        println("SPIKE positions of b8,b12,b16: start=$start afterMoves=$focused afterBlur=${listOf(y(8), y(12), y(16))}")

        assertEquals(before, y(16), 1f)
    }

    @Test
    fun releaseBelow_should_MoveTheTappedLine_When_ListIsWithinTheDeltaOfItsEnd() {
        heights = mapOf(95 to RELAXED)
        mount()
        scrollBy(10_000f)
        val atEnd = !listState.canScrollForward

        // Tapping a row that gains nothing (already tall enough) while a row below it is released.
        val (before, frames) = holding(90) { heights = emptyMap() }

        assertTrue(atEnd, "list was not at its end")
        assertTrue(report("end of list, release below", before, 90, frames) > 0)
        assertEquals(before + (RELAXED - DENSE), y(90), 1f)
    }

    @Test
    fun releaseBelow_should_LeaveTheTappedLine_When_ForwardScrollRemains() {
        heights = mapOf(95 to RELAXED)
        mount()
        scrollRow40To300()

        val (before, frames) = holding(40) { heights = emptyMap() }

        assertEquals(0, report("mid list, release below", before, 40, frames))
    }
}

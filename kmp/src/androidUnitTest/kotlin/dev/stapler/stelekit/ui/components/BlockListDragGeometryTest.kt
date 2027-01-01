// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import dev.stapler.stelekit.model.Block
import dev.stapler.stelekit.ui.theme.StelekitTheme
import dev.stapler.stelekit.ui.theme.StelekitThemeMode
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

/** Where a drag lands, judged by the rows as drawn while the pointer is down. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], qualifiers = "w360dp-h780dp-xxhdpi")
class BlockListDragGeometryTest {
    @get:Rule
    val rule = createComposeRule()

    private var blocks by mutableStateOf((1..10).map { fixtureBlock(it, "b$it") })
    private var selected by mutableStateOf(emptySet<String>())
    private var dragging by mutableStateOf(false)
    private var collapsed by mutableStateOf(emptySet<String>())
    private val scroll = ScrollState(0)
    private val moves = mutableListOf<Pair<String?, String?>>()
    private val autoSelected = mutableListOf<String>()

    private fun block(name: String): Block = blocks.single { it.content == name }

    private fun mount(viewportHeight: Int = 700) {
        rule.setContent {
            StelekitTheme(themeMode = StelekitThemeMode.LIGHT) {
                Box(Modifier.height(viewportHeight.dp).verticalScroll(scroll, enabled = !dragging)) {
                    BlockList(
                        blocks = blocks,
                        editingBlockUuid = null,
                        collapsedBlocks = collapsed,
                        selectedBlockUuids = selected,
                        isInSelectionMode = selected.isNotEmpty(),
                        onStartEditing = {},
                        onStopEditing = {},
                        onContentChange = { _, _, _ -> },
                        onLinkClick = {},
                        onNewBlock = {},
                        onSplitBlock = { _, _ -> },
                        onMoveSelectedBlocks = { parent, after -> moves += parent to after },
                        onAutoSelectForDrag = { autoSelected += it; selected = setOf(it) },
                        onDragStateChange = { dragging = it },
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    /** Row (top, height) in root pixels for the row at [index], from the bullet every row draws. */
    private fun row(index: Int): Pair<Float, Float> {
        val tops = rule.onAllNodesWithContentDescription("Select blocks", useUnmergedTree = true)
            .fetchSemanticsNodes().map { it.positionInRoot.y - BULLET_OFFSET_DP * DENSITY }
        val height = if (index + 1 < tops.size) tops[index + 1] - tops[index] else tops[index] - tops[index - 1]
        return tops[index] to height
    }

    private fun rowOf(name: String) = row(blocks.indexOf(block(name)))

    /** Long-presses the handle of the [index]th row, which starts the drag and selects the block. */
    private fun longPressHandle(index: Int) {
        val handle = rule.onAllNodesWithContentDescription("Drag to move", useUnmergedTree = true)
            .fetchSemanticsNodes()[index].boundsInRoot.center
        rule.onRoot().performTouchInput { down(handle) }
        rule.mainClock.advanceTimeBy(LONG_PRESS_MS)
        rule.waitForIdle()
    }

    /** [longPressHandle], then past touch slop so a drop target is showing. */
    private fun startDrag(index: Int) {
        longPressHandle(index)
        rule.onRoot().performTouchInput { moveBy(Offset(0f, 30f * DENSITY)) }
        rule.waitForIdle()
    }

    private fun moveTo(y: Float) {
        rule.onRoot().performTouchInput { moveTo(Offset(HANDLE_X_DP * DENSITY, y)) }
        rule.waitForIdle()
    }

    private fun release() {
        rule.onRoot().performTouchInput { up() }
        rule.waitForIdle()
    }

    private fun lowerQuarterOf(name: String): Float = rowOf(name).let { (top, height) -> top + height * 0.875f }

    @Test
    fun drag_should_MoveB5BelowB7_When_PointerOverLowerQuarterOfB7() {
        mount()

        startDrag(4)
        moveTo(lowerQuarterOf("b7"))
        release()

        assertEquals(listOf<Pair<String?, String?>>(null to block("b7").uuid.value), moves)
    }

    @Test
    fun drag_should_MoveB5BelowB7_When_ListIsScrolled() {
        mount(viewportHeight = 300)
        runBlocking { rule.runOnIdle { scroll.dispatchRawDelta(100f * DENSITY) } }
        rule.waitForIdle()
        assertTrue(scroll.value > 0, "list did not scroll")

        startDrag(4)
        moveTo(lowerQuarterOf("b7"))
        release()

        assertEquals(listOf<Pair<String?, String?>>(null to block("b7").uuid.value), moves)
    }

    /** Moves b9 to second place after the rows have been composed once. */
    private fun moveB9ToSecond() {
        val reordered = blocks.toMutableList()
        reordered.add(1, reordered.removeAt(8))
        blocks = reordered.mapIndexed { i, b -> b.copy(position = "a${i.toString().padStart(4, '0')}") }
        rule.waitForIdle()
    }

    @Test
    fun drop_should_UseTheCurrentOrder_When_DroppedAboveARowAfterReorder() {
        mount()
        moveB9ToSecond()

        startDrag(5)
        moveTo(rowOf("b2").let { (top, height) -> top + height * 0.125f })
        release()

        assertEquals(listOf<Pair<String?, String?>>(null to block("b9").uuid.value), moves)
    }

    @Test
    fun drag_should_DragTheBlockUnderTheFinger_When_OrderChanged() {
        mount()
        moveB9ToSecond()

        startDrag(1)
        moveTo(lowerQuarterOf("b7"))
        release()

        assertEquals(listOf(block("b9").uuid.value), autoSelected)
        assertEquals(listOf<Pair<String?, String?>>(null to block("b7").uuid.value), moves)
    }

    @Test
    fun ghost_should_SitAtThePointer_When_DragHeldOverB7() {
        mount()

        startDrag(4)
        val pointer = rowOf("b7").let { (top, height) -> top + height / 2f }
        moveTo(pointer)

        val ghost = rule.onNodeWithText("1 block", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val height = rowOf("b7").second
        assertTrue(
            abs(ghost.center.y - pointer) <= height,
            "ghost centre ${ghost.center.y} is more than a row (${height}px) from the pointer $pointer",
        )
        release()
    }

    @Test
    fun drag_should_NeverTargetHiddenBlock_When_ParentCollapsed() {
        val parent = blocks[1]
        blocks = blocks.map { if (it.content in setOf("b3", "b4")) it.copy(parentUuid = parent.uuid, level = 1) else it }
        mount()
        collapsed = setOf(parent.uuid.value)
        rule.waitForIdle()

        // b5 now sits where the hidden b3 was drawn.
        startDrag(5)
        moveTo(row(2).let { (top, height) -> top + height * 0.875f })
        release()

        assertEquals(listOf<Pair<String?, String?>>(null to block("b5").uuid.value), moves)
    }

    /** Row tops and text left edges in dp. */
    private fun layout(): List<Pair<Float, Float>> = blocks.mapIndexed { index, b ->
        val text = rule.onNodeWithText(b.content, useUnmergedTree = true).fetchSemanticsNode()
        row(index).first / DENSITY to text.positionInRoot.x / DENSITY
    }

    private fun assertSameLayout(expected: List<Pair<Float, Float>>, stage: String) {
        val actual = layout()
        val moved = expected.zip(actual).filter { (e, a) -> abs(e.first - a.first) > 1f || abs(e.second - a.second) > 1f }
        assertTrue(moved.isEmpty(), "$stage: (row top, text left) before and after: $moved")
    }

    @Test
    fun selection_should_NotResizeOrShiftRows_When_DragEntersSelectionMode() {
        blocks = (1..5).map { fixtureBlock(it, "b$it") }
        mount()
        val resting = layout()

        // No movement yet: the drop indicator, which takes 2dp of its own, is not part of this.
        longPressHandle(2)
        assertEquals(listOf(block("b3").uuid.value), autoSelected)
        assertSameLayout(resting, "when selection starts")
        release()
        assertSameLayout(resting, "in selection mode after release")
    }

    private companion object {
        /** Bullet top below its row's outer top: 2dp row padding and 10dp bullet padding. */
        const val BULLET_OFFSET_DP = 12f
        const val HANDLE_X_DP = 24f
        const val LONG_PRESS_MS = 1_000L
    }
}

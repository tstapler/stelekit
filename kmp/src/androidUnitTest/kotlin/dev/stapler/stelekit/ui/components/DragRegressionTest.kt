// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.components

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import dev.stapler.stelekit.model.Block
import dev.stapler.stelekit.model.BlockUuid
import dev.stapler.stelekit.ui.DensityShell
import dev.stapler.stelekit.ui.MemorySettings
import dev.stapler.stelekit.ui.density.DensityController
import dev.stapler.stelekit.ui.density.DensityTrigger
import dev.stapler.stelekit.ui.density.PageDensityFormat
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], qualifiers = "w360dp-h780dp-xxhdpi")
class DragRegressionTest {
    @get:Rule
    val rule = createComposeRule()

    private val controller = DensityController(MemorySettings())
    private val page = fixturePage()
    private lateinit var fixture: ScreenFixture
    private var dragSelect = false
    private var fontScale by mutableStateOf(1f)

    private fun mount(blocks: List<Block>, format: PageDensityFormat = PageDensityFormat.COMFORTABLE) {
        fixture = ScreenFixture(listOf(page), blocks)
        controller.requestFormat(format, DensityTrigger.SETTINGS)
        rule.setContent {
            DensityShell(controller) {
                CompositionLocalProvider(
                    LocalMultiBlockDragSelect provides dragSelect,
                    LocalDensity provides Density(LocalDensity.current.density, fontScale),
                ) { fixture.Page(page) }
            }
        }
        rule.waitForIdle()
    }

    /** `content<parent content` for every block, depth first. */
    private fun tree(): List<String> = runBlocking {
        val blocks = fixture.blockRepository.getBlocksForPage(page.uuid).first().getOrNull().orEmpty()
        fun under(parent: Block?): List<String> = blocks.filter { it.parentUuid == parent?.uuid }
            .sortedBy { it.position }
            .flatMap { listOf("${it.content}<${parent?.content.orEmpty()}") + under(it) }
        under(null)
    }

    private fun textBounds(text: String) =
        rule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun handle(index: Int) = rule.onAllNodesWithContentDescription("Drag to move", useUnmergedTree = true)[index]

    /** A tap on every handle: each gesture coroutine starts and keeps the callbacks it sees now. */
    private fun primeHandles(count: Int) = repeat(count) {
        handle(it).performTouchInput { down(center); up() }
        rule.waitForIdle()
    }

    /** The middle of a row, its drop-as-child zone. A handle row is as tall as the handle plus padding. */
    private fun rowCentre(index: Int) = handle(index).fetchSemanticsNode().boundsInRoot.center.y

    /** Long-press drag of the handle at [index] to root y [toY], a frame between events as with a finger. */
    private fun drag(index: Int, toY: Float) {
        dragFrom(handle(index).fetchSemanticsNode().boundsInRoot.center, toY)
    }

    private fun dragFrom(origin: Offset, toY: Float) {
        fun step(block: androidx.compose.ui.test.TouchInjectionScope.() -> Unit) {
            rule.onRoot().performTouchInput(block)
            rule.waitForIdle()
        }
        step { down(origin) }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        step { moveTo(Offset(origin.x, origin.y + 30f)) }
        step { moveTo(Offset(origin.x, toY)) }
        step { up() }
    }

    private val alpha = fixtureBlock(1, "alpha")
    private val bravo = fixtureBlock(2, "bravo")
    private val charlie = fixtureBlock(3, "charlie")
    private val delta = fixtureBlock(4, "delta")

    @Test
    fun drag_should_NotCreateCycle_When_ParentDroppedOnOwnDescendant() {
        val child = fixtureBlock(2, "child", level = 1, parent = alpha)
        val grandchild = fixtureBlock(3, "grandchild", level = 2, parent = child)
        mount(listOf(alpha, child, grandchild, delta))
        val before = tree()

        drag(0, rowCentre(1))

        assertEquals(before, tree())
        fixture.scope.cancel()
    }

    @Test
    fun drag_should_UseCurrentOrder_When_ReorderedAfterFirstPointerEvent() {
        mount(listOf(alpha, bravo, charlie, delta))
        primeHandles(4)
        fixture.blockStateManager.moveBlockUp(bravo.uuid)
        rule.waitForIdle()
        assertEquals(listOf("bravo<", "alpha<", "charlie<", "delta<"), tree())

        // Onto the upper part of alpha, so delta goes between bravo and alpha.
        val target = textBounds("alpha")
        drag(3, target.top + 2f)

        assertEquals(listOf("bravo<", "delta<", "alpha<", "charlie<"), tree())
        fixture.scope.cancel()
    }

    @Test
    fun drag_should_ExpandCollapsedTarget_When_CollapsedAfterFirstPointerEvent() {
        val kid = fixtureBlock(2, "kid", level = 1, parent = alpha)
        mount(listOf(alpha, kid, charlie, delta))
        primeHandles(4)
        fixture.blockStateManager.toggleBlockCollapse(alpha.uuid)
        rule.waitForIdle()

        drag(2, rowCentre(0))

        assertTrue("delta<alpha" in tree(), "${tree()}")
        assertFalse(alpha.uuid.value in fixture.blockStateManager.collapsedBlockUuids.value, "still collapsed")
        rule.onNodeWithText("kid", useUnmergedTree = true).assertExists()
        fixture.scope.cancel()
    }

    @Test
    fun moveSelectedBlocks_should_RecordNothing_When_TargetIsOwnDescendant() {
        val child = fixtureBlock(2, "child", level = 1, parent = alpha)
        mount(listOf(alpha, child))
        val before = tree()
        fixture.blockStateManager.enterSelectionMode(alpha.uuid)
        fixture.blockStateManager.moveSelectedBlocks(child.uuid, null)
        rule.waitForIdle()

        assertEquals(before, tree())
        assertFalse(fixture.blockStateManager.canUndo.value)
        fixture.scope.cancel()
    }

    @Test(timeout = 60_000)
    fun blockList_should_Compose_When_CollapsedBlockIsInCycle() {
        val a = fixtureBlock(1, "a").copy(parentUuid = BlockUuid("00000000-0000-0000-0001-000000000002"))
        val b = fixtureBlock(2, "b", parent = a)
        fixture = ScreenFixture(listOf(page), listOf(charlie))
        rule.setContent {
            BlockList(
                blocks = listOf(a, b, charlie),
                collapsedBlocks = setOf(a.uuid.value),
                editingBlockUuid = null,
                onStartEditing = {}, onStopEditing = {}, onContentChange = { _, _, _ -> }, onLinkClick = {},
                onNewBlock = {}, onSplitBlock = { _, _ -> }, onMergeBlock = {}, onBackspace = {},
                onLoadContent = {}, onIndent = {}, onOutdent = {}, onMoveUp = {}, onMoveDown = {},
                onToggleCollapse = {},
            )
        }
        rule.waitForIdle()
        fixture.scope.cancel()
    }

    @Test
    fun densitySwitch_should_NotRewind_When_NoRowStartsInViewport() {
        val tall = fixtureBlock(9, (1..400).joinToString(" ") { "word$it lorem ipsum" })
        mount((1..8).map { fixtureBlock(it, "line $it") } + tall)
        rule.onNode(hasScrollAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }
        rule.waitForIdle()
        fun tallTop() = rule.onNodeWithText("word1 lorem", substring = true, useUnmergedTree = true)
            .fetchSemanticsNode().positionInRoot.y
        assertTrue(tallTop() < 0f, "not scrolled into the tall block: ${tallTop()}")

        controller.requestFormat(PageDensityFormat.COMPACT, DensityTrigger.SETTINGS)
        rule.waitForIdle()

        assertTrue(tallTop() < 0f, "rewound to the top: ${tallTop()}")
        fixture.scope.cancel()
    }

    @Test
    fun lassoFromBullet_should_SelectRange_When_AnyFormat() {
        mount(listOf(alpha, bravo, charlie, delta))
        for (format in PageDensityFormat.entries) {
            controller.requestFormat(format, DensityTrigger.SETTINGS)
            fixture.blockStateManager.clearSelection()
            rule.waitForIdle()
            val origin = rule.onAllNodesWithContentDescription("Select blocks", useUnmergedTree = true)[0]
                .fetchSemanticsNode().boundsInRoot.center
            dragFrom(origin, textBounds("charlie").center.y)
            assertEquals(
                setOf(alpha, bravo, charlie).map { it.uuid.value }.toSet(),
                fixture.blockStateManager.selectedBlockUuids.value,
                "$format",
            )
        }
        fixture.scope.cancel()
    }

    @Test
    fun bulletHitBox_should_NotCoverText_When_AnyFormat() {
        mount(listOf(alpha, bravo))
        for (format in PageDensityFormat.entries) {
            controller.requestFormat(format, DensityTrigger.SETTINGS)
            rule.waitForIdle()
            val bullet = rule.onAllNodesWithContentDescription("Select blocks", useUnmergedTree = true)[0]
                .fetchSemanticsNode().boundsInRoot
            assertTrue(bullet.width >= 24 * 3f - 1f, "$format: ${bullet.width}")
            assertTrue(bullet.right <= textBounds("alpha").left + 0.5f, "$format: $bullet over ${textBounds("alpha")}")
        }
        fixture.scope.cancel()
    }

    @Test
    fun chevron_should_Keep20dpClearOfBullet_When_Nested() {
        // Level 1: at level 0 with no handle the list's left edge clips the chevron box.
        val mid = fixtureBlock(2, "mid", level = 1, parent = alpha)
        mount(listOf(alpha, mid, fixtureBlock(3, "kid", level = 2, parent = mid)))
        for (format in PageDensityFormat.entries) {
            controller.requestFormat(format, DensityTrigger.SETTINGS)
            rule.waitForIdle()
            fun box(description: String) = rule.onAllNodesWithContentDescription(description, useUnmergedTree = true)[1]
                .fetchSemanticsNode().boundsInRoot
            val chevron = box("Collapse")
            val bullet = box("Select blocks")
            assertTrue(chevron.width >= 24 * 3f - 1f, "$format: ${chevron.width}")
            // The bullet is drawn on top; the chevron had 20dp to itself before the bullet box moved.
            assertTrue(bullet.left - chevron.left >= 20 * 3f - 1f, "$format: $chevron under $bullet")
        }
        fixture.scope.cancel()
    }

    @Test
    fun densityHold_should_Release_When_TextDragPointerInputCancelled() {
        dragSelect = true
        mount(listOf(alpha, bravo))
        rule.onNodeWithText("alpha", useUnmergedTree = true).performMouseInput {
            moveTo(Offset(2f, centerY))
            press()
            moveBy(Offset(60f, 0f))
        }
        rule.waitForIdle()
        controller.requestFormat(PageDensityFormat.COMPACT, DensityTrigger.SETTINGS)
        assertEquals(PageDensityFormat.COMFORTABLE, controller.preferences.prefs.format, "held mid-drag")

        // Cancels the pointerInput coroutine with no pointer-up (font size changed in system settings).
        fontScale = 1.1f
        rule.waitForIdle()

        assertEquals(PageDensityFormat.COMPACT, controller.preferences.prefs.format)
        fixture.scope.cancel()
    }
}

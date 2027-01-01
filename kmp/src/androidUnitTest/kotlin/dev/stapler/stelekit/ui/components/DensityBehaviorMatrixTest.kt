// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import dev.stapler.stelekit.ui.density.DensityContext
import dev.stapler.stelekit.ui.density.InteractionMode
import dev.stapler.stelekit.ui.density.LocalDensityContext
import dev.stapler.stelekit.ui.density.PageDensityFormat
import dev.stapler.stelekit.ui.theme.StelekitTheme
import dev.stapler.stelekit.ui.theme.StelekitThemeMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val DENSITY = 3f
private const val LONG_PRESS_MS = 1_000L

/** Editing, collapsing, selecting, lassoing and reordering do the same thing whatever the row height. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], qualifiers = "w360dp-h780dp-xxhdpi")
class DensityBehaviorMatrixTest {
    @get:Rule
    val rule = createComposeRule()

    private val blocks = run {
        val parent = fixtureBlock(2, "parent")
        listOf(
            fixtureBlock(1, "first"),
            parent,
            fixtureBlock(3, "child", level = 1, parent = parent),
            fixtureBlock(4, "third"),
            fixtureBlock(5, "fourth"),
        )
    }
    private var context by mutableStateOf(DensityContext())
    private var selected by mutableStateOf(emptySet<String>())
    private var selecting by mutableStateOf(false)
    private var dragging by mutableStateOf(false)
    private var round by mutableStateOf(0)
    private val events = mutableListOf<String>()

    private fun name(uuid: String?) = blocks.firstOrNull { it.uuid.value == uuid }?.content

    private fun mount() {
        rule.setContent {
            StelekitTheme(themeMode = StelekitThemeMode.LIGHT) {
                CompositionLocalProvider(LocalDensityContext provides context) {
                    Box(Modifier.verticalScroll(rememberScrollState(), enabled = !dragging)) {
                        androidx.compose.runtime.key(round) {
                            BlockList(
                                blocks = blocks,
                                editingBlockUuid = null,
                                selectedBlockUuids = selected,
                                isInSelectionMode = selecting,
                                onStartEditing = { events += "edit ${name(it)}" },
                                onStopEditing = {},
                                onContentChange = { _, _, _ -> },
                                onLinkClick = {},
                                onNewBlock = {},
                                onSplitBlock = { _, _ -> },
                                onToggleCollapse = { events += "collapse ${name(it)}" },
                                onToggleSelect = { events += "select ${name(it)}" },
                                onEnterSelectionMode = { events += "lasso ${name(it)}" },
                                onShiftClick = { events += "extend ${name(it)}" },
                                onMoveSelectedBlocks = { parent, after -> events += "move ${name(parent)} ${name(after)}" },
                                onAutoSelectForDrag = { events += "drag ${name(it)}"; selected = setOf(it) },
                                onDragStateChange = { dragging = it },
                            )
                        }
                    }
                }
            }
        }
    }

    private fun centers(description: String) =
        rule.onAllNodesWithContentDescription(description, useUnmergedTree = true)
            .fetchSemanticsNodes().map { it.boundsInRoot.center }

    private fun longPressDrag(from: Offset, to: Offset) {
        rule.onRoot().performTouchInput { down(from) }
        rule.mainClock.advanceTimeBy(LONG_PRESS_MS)
        rule.waitForIdle()
        rule.onRoot().performTouchInput { moveBy(Offset(0f, 10f * DENSITY)) }
        rule.onRoot().performTouchInput { moveTo(to) }
        rule.waitForIdle()
        rule.onRoot().performTouchInput { up() }
        rule.waitForIdle()
    }

    private fun exercise(reorder: Boolean): List<String> {
        events.clear()
        selected = emptySet()
        selecting = false
        round++
        rule.waitForIdle()

        rule.onNodeWithText("third", useUnmergedTree = true).performClick()
        rule.onNodeWithContentDescription("Collapse", useUnmergedTree = true).performClick()
        val bullets = centers("Select blocks")
        longPressDrag(bullets[0], bullets[3])

        selecting = true
        rule.waitForIdle()
        rule.onAllNodes(isToggleable(), useUnmergedTree = true)[3].performClick()
        selecting = false
        rule.waitForIdle()

        if (reorder) {
            val handles = centers("Drag to move")
            // The lower quarter of the last row, whatever its height: rows are evenly pitched one-liners.
            val bullets = centers("Select blocks")
            val pitch = bullets[4].y - bullets[3].y
            val metrics = context.metrics()
            val bulletBelowRowTop = (metrics.rowVerticalPadding + metrics.textVerticalPadding + 9.dp).value * DENSITY
            longPressDrag(handles[0], Offset(handles[0].x, bullets[4].y - bulletBelowRowTop + pitch * 0.875f))
        }
        rule.waitForIdle()
        return events.toList()
    }

    @Test
    fun blockList_should_MatchComfortableResult_When_EditReorderCollapseSelectLassoInEachFormat() {
        mount()

        val comfortable = exercise(reorder = true)
        assertEquals(
            listOf("edit third", "collapse parent", "lasso first"),
            comfortable.take(3),
        )
        assertTrue("select third" in comfortable, "$comfortable")
        assertTrue("move null fourth" in comfortable, "$comfortable")

        for (format in PageDensityFormat.entries) {
            context = DensityContext(format = format)
            val hidden = format == PageDensityFormat.HIDDEN_HANDLE
            val expected = if (hidden) comfortable.takeWhile { !it.startsWith("drag ") } else comfortable
            assertEquals(expected, exercise(reorder = !hidden), "$format")
        }
    }

    @Test
    fun targets_should_MeetMinimumBounds_When_EachFormatAndMode() {
        mount()
        val smallest = 24f * DENSITY - 0.5f

        for (format in PageDensityFormat.entries) {
            for (mode in InteractionMode.entries) {
                context = DensityContext(format = format, mode = mode)
                for (inSelection in listOf(false, true)) {
                    selecting = inSelection
                    rule.waitForIdle()
                    val targets = buildList {
                        listOf("Collapse", "Select blocks", "Drag to move").forEach { description ->
                            rule.onAllNodesWithContentDescription(description, useUnmergedTree = true)
                                .fetchSemanticsNodes().forEach { add(description to it) }
                        }
                        rule.onAllNodes(isToggleable(), useUnmergedTree = true)
                            .fetchSemanticsNodes().forEach { add("checkbox" to it) }
                    }
                    assertTrue(targets.size >= blocks.size, "$format $mode: ${targets.size}")
                    targets.forEach { (label, node) ->
                        val bounds = node.touchBoundsInRoot
                        val own = node.size
                        assertTrue(
                            own.width >= smallest && own.height >= smallest,
                            "$format $mode selecting=$inSelection $label ${own.width}x${own.height} touch=$bounds",
                        )
                    }
                }
            }
        }
    }
}

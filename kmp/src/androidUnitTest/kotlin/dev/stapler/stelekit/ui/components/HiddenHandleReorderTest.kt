// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.stapler.stelekit.model.Block
import dev.stapler.stelekit.model.BlockUuid
import dev.stapler.stelekit.ui.DensityShell
import dev.stapler.stelekit.ui.MemorySettings
import dev.stapler.stelekit.ui.density.DensityController
import dev.stapler.stelekit.ui.density.DensityTrigger
import dev.stapler.stelekit.ui.density.HIDDEN_HANDLE_EXPLANATION
import dev.stapler.stelekit.ui.density.PageDensityFormat
import dev.stapler.stelekit.ui.state.NO_SIBLING_TO_MOVE_PAST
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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], qualifiers = "w360dp-h780dp-xxhdpi")
class HiddenHandleReorderTest {
    @get:Rule
    val rule = createComposeRule()

    private val notices = mutableListOf<String>()
    private val controller = DensityController(MemorySettings()) { notices += it }
    private val page = fixturePage()
    private val first = fixtureBlock(1, "alpha")
    private val second = fixtureBlock(2, "bravo")
    private val child = fixtureBlock(3, "bravo child", level = 1, parent = second)
    private val last = fixtureBlock(4, "charlie")
    private val fixture = ScreenFixture(listOf(page), listOf(first, second, child, last))

    private fun mount(format: PageDensityFormat) {
        controller.requestFormat(format, DensityTrigger.SETTINGS)
        rule.setContent {
            DensityShell(controller) {
                Box {
                    fixture.Page(page)
                }
            }
        }
        rule.waitForIdle()
    }

    /** Block contents in the order the repository now holds them, depth first. */
    private fun order(): List<String> = runBlocking {
        val blocks = fixture.blockRepository.getBlocksForPage(page.uuid).first().getOrNull().orEmpty()
        fun under(parent: BlockUuid?): List<Block> =
            blocks.filter { it.parentUuid == parent }.sortedBy { it.position }.flatMap { listOf(it) + under(it.uuid) }
        under(null).map { it.content }
    }

    private fun edit(block: Block) {
        fixture.blockStateManager.requestEditBlock(block.uuid)
        rule.waitForIdle()
    }

    private fun tap(description: String) {
        rule.onNodeWithContentDescription(description).performClick()
        rule.waitForIdle()
    }

    @Test
    fun toolbarAndSemanticsActions_should_MoveSubtree_When_HandleHidden() {
        mount(PageDensityFormat.HIDDEN_HANDLE)
        rule.onAllNodesWithContentDescription("Drag to move", useUnmergedTree = true).fetchSemanticsNodes()
            .let { assertEquals(0, it.size) }

        edit(second)
        tap("Move Up")
        assertEquals(listOf("bravo", "bravo child", "alpha", "charlie"), order())
        tap("Move Down")
        assertEquals(listOf("alpha", "bravo", "bravo child", "charlie"), order())

        fixture.blockStateManager.requestEditBlock(null)
        rule.waitForIdle()
        val actions = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .mapNotNull { it.config.getOrNull(SemanticsActions.CustomActions) }
        assertEquals(4, actions.size)
        assertEquals(listOf("Move up", "Move down", "Indent", "Outdent"), actions[1].map { it.label })
        rule.runOnIdle { actions[1].first { it.label == "Move up" }.action() }
        rule.waitForIdle()
        assertEquals(listOf("bravo", "bravo child", "alpha", "charlie"), order())
        fixture.scope.cancel()
    }

    @Test
    fun moveUp_should_BeNoOpWithFeedback_When_FirstSibling() {
        mount(PageDensityFormat.HIDDEN_HANDLE)
        val before = order()

        edit(first)
        rule.onNodeWithContentDescription("Move Up").performClick()
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithText(NO_SIBLING_TO_MOVE_PAST).assertExists()
        assertEquals(before, order())

        rule.mainClock.advanceTimeBy(3_000)
        edit(last)
        rule.onNodeWithContentDescription("Move Down").performClick()
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithText(NO_SIBLING_TO_MOVE_PAST).assertExists()
        assertEquals(before, order())
        fixture.scope.cancel()
    }

    @Test
    fun hiddenFormat_should_ExplainWhereReorderWent_When_FirstSelected() {
        mount(PageDensityFormat.COMFORTABLE)

        controller.requestFormat(PageDensityFormat.HIDDEN_HANDLE, DensityTrigger.TOP_BAR)
        controller.requestFormat(PageDensityFormat.COMPACT, DensityTrigger.TOP_BAR)
        controller.requestFormat(PageDensityFormat.HIDDEN_HANDLE, DensityTrigger.COMMAND_PALETTE)

        assertEquals(listOf(HIDDEN_HANDLE_EXPLANATION), notices)
        fixture.scope.cancel()
    }

    @Test
    fun user_should_MoveBlockInTwoActions_When_AnyFormat() {
        mount(PageDensityFormat.COMFORTABLE)
        for (format in PageDensityFormat.entries) {
            controller.requestFormat(format, DensityTrigger.SETTINGS)
            rule.waitForIdle()
            val before = order()
            // Action 1: tap the block. Action 2: tap the toolbar arrow.
            rule.onNodeWithText("charlie", useUnmergedTree = true).performClick()
            rule.waitForIdle()
            tap("Move Up")
            assertEquals(before.indexOf("charlie") - if (before.indexOf("charlie") == 3) 2 else 1, order().indexOf("charlie"), "$format")
            tap("Move Down")
            assertEquals(before, order(), "$format")
            fixture.blockStateManager.requestEditBlock(null)
            rule.waitForIdle()
        }
        fixture.scope.cancel()
    }
}

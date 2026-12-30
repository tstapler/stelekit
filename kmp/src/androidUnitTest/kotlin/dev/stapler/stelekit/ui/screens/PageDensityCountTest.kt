// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.screens

import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import dev.stapler.stelekit.model.PageUuid
import dev.stapler.stelekit.repository.JournalService
import dev.stapler.stelekit.ui.components.ScreenFixture
import dev.stapler.stelekit.ui.components.fixtureBlock
import dev.stapler.stelekit.ui.components.fixturePage
import dev.stapler.stelekit.ui.density.DensityContext
import dev.stapler.stelekit.ui.density.LocalDensityContext
import dev.stapler.stelekit.ui.density.PageDensityFormat
import dev.stapler.stelekit.ui.density.PointerClass
import dev.stapler.stelekit.ui.theme.StelekitTheme
import dev.stapler.stelekit.ui.theme.StelekitThemeMode
import kotlinx.coroutines.cancel
import kotlinx.datetime.LocalDate
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertTrue

/** How much of a page each density format puts on screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], qualifiers = "w360dp-h780dp-xxhdpi")
class PageDensityCountTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun journalsView_should_ShrinkDayChrome_When_Dense() {
        val days = listOf(28, 27).map { day ->
            fixturePage(name = "2026-03-$day", uuid = PageUuid("00000000-0000-0000-0000-0000000000$day"))
                .copy(isJournal = true, journalDate = LocalDate(2026, 3, day))
        }
        val blocks = days.mapIndexed { i, day -> fixtureBlock(i + 1, "entry ${i + 1}", pageUuid = day.uuid) }
        val fixture = ScreenFixture(days, blocks)
        val journals = JournalsViewModel(
            JournalService(fixture.pageRepository, fixture.blockRepository),
            fixture.blockStateManager,
            fixture.scope,
        )
        var density by mutableStateOf(DensityContext())
        rule.setContent {
            CompositionLocalProvider(LocalDensityContext provides density) {
                StelekitTheme(themeMode = StelekitThemeMode.LIGHT) {
                    Surface { JournalsView(viewModel = journals, isDebugMode = false, onLinkClick = {}) }
                }
            }
        }

        /** From the first day's text to the second day's, so day chrome dominates. */
        fun betweenDays(): Float {
            rule.waitForIdle()
            fun top(text: String) = rule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
            return top("entry 2") - top("entry 1")
        }

        val comfortable = betweenDays()
        density = DensityContext(format = PageDensityFormat.COMPACT)
        val compact = betweenDays()
        fixture.scope.cancel()

        // Row padding and the handle account for at most 20dp of the difference.
        assertTrue(comfortable - compact > ROW_SHRINK_PX, "comfortable=$comfortable compact=$compact")
    }

    private fun visibleBlocksPerFormat(contexts: List<DensityContext>, viewportHeight: Int): List<Int> {
        val page = fixturePage()
        val fixture = ScreenFixture(listOf(page), (1..100).map { fixtureBlock(it, "line $it") })
        var active by mutableStateOf(contexts.first())
        rule.setContent { CompositionLocalProvider(LocalDensityContext provides active) { fixture.Page(page) } }
        val counts = contexts.map { context ->
            active = context
            rule.waitForIdle()
            rule.onAllNodes(hasText("line ", substring = true), useUnmergedTree = true).fetchSemanticsNodes()
                .count { (it.positionInRoot.y + it.size.height) / DENSITY <= viewportHeight }
        }
        fixture.scope.cancel()
        println("VISIBLE ${contexts.map { it.format }} $counts")
        return counts
    }

    private fun assertAtLeastHalfAgain(counts: List<Int>) {
        counts.drop(1).forEach { assertTrue(it >= counts.first() * 1.5f, "$counts") }
    }

    @Test
    fun pageView_should_ShowAtLeast1_5xBlocks_When_DensestFormatOnPhone() {
        val contexts = listOf(PageDensityFormat.COMFORTABLE, PageDensityFormat.COMPACT, PageDensityFormat.HIDDEN_HANDLE)
            .map { DensityContext(format = it) }
        assertAtLeastHalfAgain(visibleBlocksPerFormat(contexts, 780))
    }

    @Test
    @Config(sdk = [29], qualifiers = "w1280dp-h800dp-xxhdpi")
    fun pageView_should_ShowAtLeast1_5xBlocks_When_EachFormatOnDesktop() {
        val contexts = PageDensityFormat.entries.map { DensityContext(format = it, pointerClass = PointerClass.FINE) }
        assertAtLeastHalfAgain(visibleBlocksPerFormat(contexts, 800))
    }

    private companion object {
        const val DENSITY = 3f
        const val ROW_SHRINK_PX = 20f * 3f
    }
}

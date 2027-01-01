// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.components

import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.ui.test.junit4.createComposeRule
import dev.stapler.stelekit.ui.DensityShell
import dev.stapler.stelekit.ui.MemorySettings
import dev.stapler.stelekit.ui.density.DensityController
import dev.stapler.stelekit.ui.density.DensityTrigger
import dev.stapler.stelekit.ui.density.PageDensityFormat
import kotlinx.coroutines.cancel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertTrue

private const val BLOCKS = 2_000

/** What a focus move and a format switch cost on a very long page. Times are printed, not asserted. */
@OptIn(InternalComposeTracingApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], qualifiers = "w360dp-h780dp-xxhdpi")
class DensityLargePageTest {
    @get:Rule
    val rule = createComposeRule()

    private var rowCompositions = 0

    private val tracer = object : CompositionTracer {
        override fun isTraceInProgress() = true
        override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
            if (info.startsWith("dev.stapler.stelekit.ui.components.BlockItem (")) rowCompositions++
        }
        override fun traceEventEnd() = Unit
    }

    private fun millis(action: () -> Unit): Long {
        val start = System.nanoTime()
        action()
        rule.waitForIdle()
        return (System.nanoTime() - start) / 1_000_000
    }

    @Test
    fun focusMove_should_RecomposeOnlyTwoRows_When_2000Blocks() {
        val controller = DensityController(MemorySettings())
        val page = fixturePage()
        val blocks = (1..BLOCKS).map { fixtureBlock(it, "line $it") }
        val fixture = ScreenFixture(listOf(page), blocks)
        Composer.setTracer(tracer)
        try {
            rule.setContent { DensityShell(controller) { fixture.Page(page) } }
            rule.waitForIdle()
            assertTrue(rowCompositions >= BLOCKS, "the tracer saw $rowCompositions rows")

            fun focus(index: Int) = fixture.blockStateManager.requestEditBlock(blocks[index].uuid)

            for (format in listOf(PageDensityFormat.COMFORTABLE, PageDensityFormat.COMPACT)) {
                val switch = millis { controller.requestFormat(format, DensityTrigger.SETTINGS) }
                millis { focus(FIRST) }
                val moves = (1..MOVES).map { move ->
                    rowCompositions = 0
                    val time = millis { focus(FIRST + move) }
                    time to rowCompositions
                }
                println("LARGEPAGE $format switchMs=$switch focusMoveMs=${moves.map { it.first }} rows=${moves.map { it.second }}")
                moves.forEach { (_, rows) -> assertTrue(rows in 1..MAX_ROW_COMPOSITIONS, "$format: $rows rows recomposed") }
            }
        } finally {
            Composer.setTracer(null)
            fixture.scope.cancel()
        }
    }

    private companion object {
        const val FIRST = 5
        const val MOVES = 5

        /** The row losing focus and the row gaining it, each at most twice. */
        const val MAX_ROW_COMPOSITIONS = 4
    }
}

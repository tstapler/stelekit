// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.density

import androidx.compose.ui.unit.dp
import io.kotest.matchers.comparables.shouldBeGreaterThan
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.shouldBe
import io.kotest.property.Arb
import io.kotest.property.arbitrary.boolean
import io.kotest.property.arbitrary.enum
import io.kotest.property.checkAll
import kotlinx.coroutines.test.runTest
import kotlin.test.Test

class ResolveMetricsTest {

    private fun metrics(
        format: PageDensityFormat,
        pointer: PointerClass = PointerClass.COARSE,
        mode: InteractionMode = InteractionMode.READING,
        activity: RowActivity = RowActivity.IDLE,
        relax: Boolean = true,
    ) = resolveMetrics(format, pointer, mode, activity, relax)

    @Test
    fun resolveMetrics_should_EqualTodayLiterals_When_Comfortable() {
        val m = metrics(PageDensityFormat.COMFORTABLE)

        m.handle shouldBe HandleSpec.Shown(48.dp, 48.dp)
        m.rowVerticalPadding shouldBe 2.dp
        m.textVerticalPadding shouldBe 4.dp
        m.indentStep shouldBe 24.dp
        m.pageHorizontalPadding shouldBe 24.dp
        m.indentGuideOffset shouldBe 30.dp
        m.dragGhostOffset shouldBe 24.dp
        m.childDropZoneFloor shouldBe 12.dp
    }

    @Test
    fun resolveMetrics_should_ReturnDenseRowTokens_When_CompactOrHiddenInReading() {
        for (pointer in PointerClass.entries) {
            val compact = metrics(PageDensityFormat.COMPACT, pointer)
            compact.handle shouldBe HandleSpec.Shown(32.dp, 32.dp)
            compact.rowVerticalPadding shouldBe 0.dp
            val hidden = metrics(PageDensityFormat.HIDDEN_HANDLE, pointer)
            hidden.handle shouldBe HandleSpec.Hidden
            hidden.rowVerticalPadding shouldBe 0.dp
        }
        metrics(PageDensityFormat.TIGHT_ON_POINTER, PointerClass.FINE).handle shouldBe HandleSpec.Shown(24.dp, 24.dp)
    }

    @Test
    fun resolveMetrics_should_KeepComfortableRow_When_TightOnPointerOnCoarse() {
        metrics(PageDensityFormat.TIGHT_ON_POINTER, PointerClass.COARSE) shouldBe BlockMetrics.Comfortable
    }

    @Test
    fun resolveMetrics_should_TightenIndentMarginAndHeading_When_Dense() {
        val dense = metrics(PageDensityFormat.COMPACT)

        dense.indentStep shouldBeLessThan BlockMetrics.Comfortable.indentStep
        dense.pageHorizontalPadding shouldBeLessThan BlockMetrics.Comfortable.pageHorizontalPadding
        dense.chrome.journalDayGap shouldBeLessThan BlockMetrics.Comfortable.chrome.journalDayGap
        dense.headingTopPadding shouldBeGreaterThan dense.textVerticalPadding
    }

    @Test
    fun resolveMetrics_should_Return48dpHandle_When_EditingMode() = runTest {
        checkAll(Arb.enum<PageDensityFormat>(), Arb.enum<PointerClass>(), Arb.enum<RowActivity>()) { f, p, a ->
            metrics(f, p, InteractionMode.EDITING, a).handle shouldBe HandleSpec.Shown(48.dp, 48.dp)
        }
    }

    @Test
    fun resolveMetrics_should_ReturnComfortable_When_EditingModeAndFocused() = runTest {
        checkAll(Arb.enum<PageDensityFormat>(), Arb.enum<PointerClass>(), Arb.boolean()) { f, p, relax ->
            metrics(f, p, InteractionMode.EDITING, RowActivity.FOCUSED, relax) shouldBe BlockMetrics.Comfortable
        }
    }

    @Test
    fun resolveMetrics_should_GrowOnlyFocusedRow_When_RelaxEnabled() = runTest {
        metrics(PageDensityFormat.HIDDEN_HANDLE, activity = RowActivity.FOCUSED).rowMinHeight shouldBe 48.dp
        metrics(PageDensityFormat.HIDDEN_HANDLE).rowMinHeight shouldBe 0.dp
        // Focus may only change what grows a row downwards, so text never rewraps or shifts.
        checkAll(Arb.enum<PageDensityFormat>(), Arb.enum<PointerClass>(), Arb.boolean()) { f, p, relax ->
            val idle = metrics(f, p, relax = relax)
            val focused = metrics(f, p, activity = RowActivity.FOCUSED, relax = relax)
            focused.copy(rowMinHeight = idle.rowMinHeight, handle = idle.handle) shouldBe idle
            (focused.handle as? HandleSpec.Shown)?.width shouldBe (idle.handle as? HandleSpec.Shown)?.width
        }
    }

    @Test
    fun resolveMetrics_should_IgnoreFocus_When_RelaxOffOrComfortable() = runTest {
        checkAll(Arb.enum<PageDensityFormat>(), Arb.enum<PointerClass>()) { f, p ->
            metrics(f, p, activity = RowActivity.FOCUSED, relax = false) shouldBe metrics(f, p, relax = false)
        }
        checkAll(Arb.enum<PointerClass>()) { p ->
            metrics(PageDensityFormat.COMFORTABLE, p, activity = RowActivity.FOCUSED) shouldBe BlockMetrics.Comfortable
        }
    }
}

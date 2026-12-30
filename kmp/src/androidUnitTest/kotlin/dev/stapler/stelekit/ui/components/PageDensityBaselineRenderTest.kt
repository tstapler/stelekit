// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.components

import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import dev.stapler.stelekit.model.PageUuid
import dev.stapler.stelekit.repository.JournalService
import dev.stapler.stelekit.ui.screens.JournalsView
import dev.stapler.stelekit.ui.screens.JournalsViewModel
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

/** How pages look with no density preference, captured before any density refactor. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], qualifiers = "w360dp-h780dp-xxhdpi")
class PageDensityBaselineRenderTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun render_should_MatchPreRefactorBaseline_When_NoStoredPreference() {
        val page = fixturePage(name = "Density baseline")
        val fixture = ScreenFixture(listOf(page), captureBlocks())
        rule.setContent { fixture.Page(page) }
        rule.waitForIdle()

        rule.onRoot().captureRoboImage("density-baseline-page.png")
        fixture.scope.cancel()
    }

    @Test
    fun render_should_MatchPreRefactorBaseline_When_JournalDay() {
        val uuid = PageUuid("00000000-0000-0000-0000-000000000077")
        // A fixed date: a capture must not depend on the clock.
        val day = fixturePage(name = "2026-03-28", uuid = uuid)
            .copy(isJournal = true, journalDate = LocalDate(2026, 3, 28))
        val fixture = ScreenFixture(listOf(day), captureBlocks(pageUuid = uuid))
        val journals = JournalsViewModel(
            JournalService(fixture.pageRepository, fixture.blockRepository),
            fixture.blockStateManager,
            fixture.scope,
        )
        rule.setContent {
            StelekitTheme(themeMode = StelekitThemeMode.LIGHT) {
                Surface { JournalsView(viewModel = journals, isDebugMode = false, onLinkClick = {}) }
            }
        }
        rule.waitForIdle()

        rule.onRoot().captureRoboImage("density-baseline-journal.png")
        fixture.scope.cancel()
    }
}

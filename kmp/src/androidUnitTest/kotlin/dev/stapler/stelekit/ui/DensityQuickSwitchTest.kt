// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.stapler.stelekit.ui.components.ScreenFixture
import dev.stapler.stelekit.ui.components.TopBar
import dev.stapler.stelekit.ui.components.fixtureBlock
import dev.stapler.stelekit.ui.components.fixturePage
import dev.stapler.stelekit.ui.density.DensityController
import dev.stapler.stelekit.ui.density.DensityTrigger
import dev.stapler.stelekit.ui.density.PageDensityFormat
import dev.stapler.stelekit.ui.theme.StelekitTheme
import dev.stapler.stelekit.ui.theme.StelekitThemeMode
import kotlinx.coroutines.cancel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.roundToInt
import kotlin.test.assertEquals

private const val DENSITY = 3f

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], qualifiers = "w360dp-h780dp-xxhdpi")
class DensityQuickSwitchTest {
    @get:Rule
    val rule = createComposeRule()

    private val settings = MemorySettings()
    private val notices = mutableListOf<String>()
    private val controller = DensityController(settings) { notices += it }
    private val page = fixturePage()
    private val fixture = ScreenFixture(listOf(page), (1..5).map { fixtureBlock(it, "line $it") })

    private fun mount() {
        rule.setContent {
            DensityShell(controller) {
                Column {
                    StelekitTheme(themeMode = StelekitThemeMode.LIGHT) {
                        CompositionLocalProvider(LocalWindowSizeClass provides WindowSizeClass.COMPACT) {
                            TopBar(
                                appState = AppState(),
                                platformSettings = settings,
                                onSettingsClick = {},
                                onNewPageClick = {},
                                onNavigate = {},
                                onThemeChange = {},
                                onLanguageChange = {},
                                onResetOnboarding = {},
                                onToggleDebug = {},
                                densityFormat = controller.preferences.prefs.format,
                                onDensityChange = { controller.requestFormat(it, DensityTrigger.TOP_BAR) },
                            )
                        }
                    }
                    fixture.Page(page)
                }
            }
        }
        rule.waitForIdle()
    }

    private fun pitch(): Int {
        rule.waitForIdle()
        val (a, b) = rule.onAllNodesWithContentDescription("Select blocks", useUnmergedTree = true)
            .fetchSemanticsNodes().map { it.positionInRoot.y / DENSITY }
        return (b - a).roundToInt()
    }

    private fun pickFromOverflow(label: String) {
        rule.onNodeWithContentDescription("More options").performClick()
        rule.onNodeWithText(label).performClick()
        rule.waitForIdle()
    }

    @Test
    fun topBarMenu_should_ApplyCompact_When_Picked() {
        mount()

        pickFromOverflow("Compact")

        assertEquals(PageDensityFormat.COMPACT, controller.preferences.prefs.format)
        assertEquals("compact", settings.store["page_density_format"])
        rule.onNodeWithContentDescription("More options").performClick()
        rule.onNodeWithText("Compact").assertIsSelected()
        fixture.scope.cancel()
    }

    @Test
    fun openPage_should_RepaintWithoutRestart_When_FormatPicked() {
        mount()
        assertEquals(52, pitch())

        pickFromOverflow("Compact")
        assertEquals(32, pitch())

        pickFromOverflow("Comfortable")
        assertEquals(52, pitch())
        assertEquals(emptyList(), notices)
        fixture.scope.cancel()
    }

    @Test
    fun requestDensityChange_should_ApplyOnRelease_When_FormatOrModeChangedDuringDrag() {
        mount()

        controller.hold("drag")
        controller.requestFormat(PageDensityFormat.COMPACT, DensityTrigger.COMMAND_PALETTE)
        assertEquals(PageDensityFormat.COMFORTABLE, controller.preferences.prefs.format)
        assertEquals(52, pitch())

        controller.release("drag")
        assertEquals(PageDensityFormat.COMPACT, controller.preferences.prefs.format)
        assertEquals(32, pitch())
        fixture.scope.cancel()
    }
}

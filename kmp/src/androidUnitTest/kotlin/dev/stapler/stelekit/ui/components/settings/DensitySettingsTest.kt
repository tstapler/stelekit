// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.components.settings

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.stapler.stelekit.ui.MemorySettings
import dev.stapler.stelekit.ui.components.TablePreferences
import dev.stapler.stelekit.ui.density.DensityController
import dev.stapler.stelekit.ui.density.DensityTrigger
import dev.stapler.stelekit.ui.density.PageDensityFormat
import dev.stapler.stelekit.ui.density.label
import dev.stapler.stelekit.ui.i18n.Language
import dev.stapler.stelekit.ui.theme.StelekitTheme
import dev.stapler.stelekit.ui.theme.StelekitThemeMode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals

private const val DENSITY = 3f

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], qualifiers = "w360dp-h780dp-xxhdpi")
class DensitySettingsTest {
    @get:Rule
    val rule = createComposeRule()

    private val settings = MemorySettings()
    private val notices = mutableListOf<String>()
    private val controller = DensityController(settings) { notices += it }

    private fun mountSection() {
        rule.setContent {
            StelekitTheme(themeMode = StelekitThemeMode.LIGHT) {
                Box(Modifier.verticalScroll(rememberScrollState())) { DensitySettingsSection(controller) }
            }
        }
    }

    private fun radio(format: PageDensityFormat) =
        rule.onNode(isSelectable() and hasText(format.label))

    /** Distance in dp between the first two preview bullets. */
    private fun previewPitch(): Float {
        rule.waitForIdle()
        val (a, b) = rule.onAllNodes(
            hasContentDescription("Select blocks") and hasAnyAncestor(hasTestTag(DENSITY_PREVIEW_TAG)),
            useUnmergedTree = true,
        ).fetchSemanticsNodes().map { it.positionInRoot.y / DENSITY }
        return b - a
    }

    @Test
    fun settings_should_PersistAndRepaintPreview_When_RadioPicked() {
        mountSection()
        val comfortable = previewPitch()

        radio(PageDensityFormat.HIDDEN_HANDLE).performScrollTo().performClick()

        radio(PageDensityFormat.HIDDEN_HANDLE).assertIsSelected()
        assertEquals("hidden_handle", settings.store["page_density_format"])
        assertEquals(true, previewPitch() < comfortable)
        assertEquals(emptyList(), notices)
    }

    @Test
    fun under48dpNote_should_ShowOnlyOnAffectedFormats_When_SettingsOpen() {
        mountSection()

        rule.onAllNodes(hasText(UNDER_48DP_NOTICE), useUnmergedTree = true).fetchSemanticsNodes()
            .let { assertEquals(2, it.size) }
        for (format in PageDensityFormat.entries) {
            val affected = format == PageDensityFormat.COMPACT || format == PageDensityFormat.HIDDEN_HANDLE
            rule.onAllNodes(isSelectable() and hasText(format.label) and hasText(UNDER_48DP_NOTICE))
                .fetchSemanticsNodes().let { assertEquals(if (affected) 1 else 0, it.size, "$format") }
        }
    }

    @Test
    fun user_should_ChangeFormatInThreeActions_When_OnAnyPage() {
        var open by mutableStateOf(false)
        rule.setContent {
            StelekitTheme(themeMode = StelekitThemeMode.LIGHT) {
                TextButton(onClick = { open = true }) { Text("Open settings") }
                SettingsDialog(
                    visible = open,
                    onDismiss = { open = false },
                    currentTheme = StelekitThemeMode.LIGHT,
                    onThemeChange = {},
                    currentLanguage = Language.ENGLISH,
                    onLanguageChange = {},
                    onReindex = {},
                    densityController = controller,
                )
            }
        }

        rule.onNodeWithText("Open settings").performClick()
        rule.onNodeWithText("Editor").performClick()
        radio(PageDensityFormat.COMPACT).performScrollTo().performClick()

        assertEquals(PageDensityFormat.COMPACT, controller.preferences.prefs.format)
    }

    @Test
    fun tableDensity_should_NotChange_When_PageDensityChanges() {
        val tables = TablePreferences(settings)
        val before = tables.prefs

        PageDensityFormat.entries.forEach { controller.requestFormat(it, DensityTrigger.SETTINGS) }

        assertEquals(before, tables.prefs)
        assertEquals(before, TablePreferences(settings).prefs)
    }
}

// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.review

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import dev.stapler.stelekit.ui.MemorySettings
import dev.stapler.stelekit.ui.components.ScreenFixture
import dev.stapler.stelekit.ui.components.fixturePage
import dev.stapler.stelekit.ui.components.longNoteBlocks
import dev.stapler.stelekit.ui.components.settings.DensitySettingsSection
import dev.stapler.stelekit.ui.density.DensityContext
import dev.stapler.stelekit.ui.density.DensityController
import dev.stapler.stelekit.ui.density.LocalDensityContext
import dev.stapler.stelekit.ui.density.PageDensityFormat
import dev.stapler.stelekit.ui.density.PointerClass
import dev.stapler.stelekit.ui.theme.StelekitTheme
import dev.stapler.stelekit.ui.theme.StelekitThemeMode
import kotlinx.coroutines.cancel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Owner-review renders of the shipped formats: `scripts/ui-review.sh DensityFormatsReviewRenderTest`.
 * In a normal test run it only mounts each variant; nothing is captured or compared, so there are no goldens.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [29], qualifiers = "w360dp-h780dp-xxhdpi")
class DensityFormatsReviewRenderTest {
    @get:Rule
    val rule = createComposeRule()

    private val formats = listOf(
        "A-comfortable" to PageDensityFormat.COMFORTABLE,
        "B-compact" to PageDensityFormat.COMPACT,
        "C-compact-no-handle" to PageDensityFormat.HIDDEN_HANDLE,
    )

    @Test
    fun longNote() {
        val page = fixturePage(name = "Garden plan")
        val fixture = ScreenFixture(listOf(page), longNoteBlocks())
        var context by mutableStateOf(DensityContext(pointerClass = PointerClass.COARSE))
        rule.setContent { CompositionLocalProvider(LocalDensityContext provides context) { fixture.Page(page) } }

        for ((id, format) in formats) {
            context = DensityContext(format = format, pointerClass = PointerClass.COARSE)
            rule.waitForIdle()
            capture("longnote__${id}__light.png")
        }
        fixture.scope.cancel()
    }

    @Test
    fun settingsSection() {
        rule.setContent {
            StelekitTheme(StelekitThemeMode.LIGHT) {
                // Scrolled, as in the Settings dialog: unbounded height is what the preview rows expect.
                Surface {
                    DensitySettingsSection(
                        DensityController(MemorySettings()),
                        Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                    )
                }
            }
        }
        rule.waitForIdle()
        capture("settings__A-page-density-section__light.png")
    }

    private fun capture(name: String) {
        if (System.getProperty("stelekit.ui.review") == "true") rule.onRoot().captureRoboImage(name)
    }
}

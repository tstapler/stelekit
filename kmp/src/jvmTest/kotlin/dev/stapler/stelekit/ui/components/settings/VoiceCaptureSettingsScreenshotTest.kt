// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
package dev.stapler.stelekit.ui.components.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import dev.stapler.stelekit.ui.fixtures.InMemorySettings
import dev.stapler.stelekit.ui.theme.StelekitTheme
import dev.stapler.stelekit.ui.theme.StelekitThemeMode
import dev.stapler.stelekit.voice.VoiceSettings
import io.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test

/**
 * Screenshot part of [VoiceCaptureSettingsTest]; the `*ScreenshotTest.kt` name puts it in
 * `//kmp/src/jvmTest/kotlin:jvm_screenshot_tests`.
 */
class VoiceCaptureSettingsScreenshotTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    /**
     * UX Acceptance Test (validation.md): "No dead ends — retiring VoiceCaptureSettings
     * credential fields leaves a redirect note." To record:
     * `scripts/screenshots.sh record desktop`
     */
    @Test
    fun screen_should_RenderCorrectly_WithoutRemovedFields() {
        val voiceSettings = VoiceSettings(InMemorySettings())

        composeTestRule.setContent {
            StelekitTheme(themeMode = StelekitThemeMode.LIGHT) {
                Column {
                    VoiceCaptureSettings(voiceSettings = voiceSettings, onRebuildPipeline = {})
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onRoot().captureRoboImage("voice_capture_settings_no_plaintext_keys.png")
    }
}

// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.components.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import dev.stapler.stelekit.platform.Settings
import dev.stapler.stelekit.platform.stripsLinkTracking
import dev.stapler.stelekit.ui.components.STRIP_LINK_TRACKING_LABEL
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@Config(sdk = [29], qualifiers = "w480dp-h1600dp")
@RunWith(RobolectricTestRunner::class)
class EditorSettingsLinkTrackingTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private class MapSettings : Settings {
        val bools = mutableMapOf<String, Boolean>()
        override fun getBoolean(key: String, defaultValue: Boolean) = bools[key] ?: defaultValue
        override fun putBoolean(key: String, value: Boolean) { bools[key] = value }
        override fun getString(key: String, defaultValue: String) = defaultValue
        override fun putString(key: String, value: String) {}
        override fun containsKey(key: String) = bools.containsKey(key)
    }

    @Test
    fun linkTrackingSwitch_should_StartOn_AndPersistEachChange() {
        val settings = MapSettings()
        composeTestRule.setContent { MaterialTheme { EditorSettings(annotatorSettings = settings) } }
        val switch = composeTestRule.onNodeWithText(STRIP_LINK_TRACKING_LABEL)
        switch.assertIsOn()

        switch.performSemanticsAction(SemanticsActions.OnClick)
        switch.assertIsOff()
        assertEquals(false, settings.stripsLinkTracking())

        switch.performSemanticsAction(SemanticsActions.OnClick)
        switch.assertIsOn()
        assertEquals(true, settings.stripsLinkTracking())
    }
}

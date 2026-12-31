// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.density

import dev.stapler.stelekit.platform.Settings
import kotlin.test.Test
import kotlin.test.assertEquals

private class MemorySettings(var failWrites: Boolean = false) : Settings {
    val store = mutableMapOf<String, String>()
    private fun checkWrite() { if (failWrites) error("write failed") }
    override fun getBoolean(key: String, defaultValue: Boolean): Boolean = store[key]?.toBoolean() ?: defaultValue
    override fun putBoolean(key: String, value: Boolean) { checkWrite(); store[key] = value.toString() }
    override fun getString(key: String, defaultValue: String): String = store[key] ?: defaultValue
    override fun putString(key: String, value: String) { checkWrite(); store[key] = value }
    override fun containsKey(key: String): Boolean = key in store
}

class DensityPreferencesTest {
    @Test
    fun read_should_ReturnComfortableDefaults_When_KeyMissingOrUnknown() {
        assertEquals(DensityPrefs(), DensityPreferences(MemorySettings()).prefs)
        assertEquals(DensityPrefs(), DensityPreferences(null).prefs)
        val unknown = MemorySettings().apply { putString(PAGE_DENSITY_FORMAT_KEY, "microscopic") }
        assertEquals(PageDensityFormat.COMFORTABLE, DensityPreferences(unknown).prefs.format)
    }

    @Test
    fun read_should_DefaultEachKeyIndependently_When_ValuesCorrupt() {
        val settings = MemorySettings().apply {
            putString(PAGE_DENSITY_FORMAT_KEY, "compact")
            putString(PAGE_DENSITY_MODE_KEY, "???")
        }
        val prefs = DensityPreferences(settings).prefs
        assertEquals(PageDensityFormat.COMPACT, prefs.format)
        assertEquals(InteractionMode.READING, prefs.mode)
        assertEquals(true, prefs.relaxWhileEditing)
        assertEquals(true, prefs.tapToEdit)
    }

    @Test
    fun update_should_RoundTripEveryFormat_When_ReadByNewInstance() {
        val settings = MemorySettings()
        PageDensityFormat.entries.forEach { format ->
            val written = DensityPrefs(format, relaxWhileEditing = false, tapToEdit = false, mode = InteractionMode.EDITING)
            DensityPreferences(settings).update { written }
            assertEquals(written, DensityPreferences(settings).prefs)
        }
    }

    @Test
    fun update_should_EmitNewPrefs_When_FormatChanged() {
        val preferences = DensityPreferences(MemorySettings())
        preferences.update { it.copy(format = PageDensityFormat.HIDDEN_HANDLE) }
        assertEquals(PageDensityFormat.HIDDEN_HANDLE, preferences.prefs.format)
    }

    @Test
    fun update_should_KeepChoiceForSession_When_SettingsWriteFails() {
        val preferences = DensityPreferences(MemorySettings(failWrites = true))
        preferences.update { it.copy(format = PageDensityFormat.COMPACT) }
        assertEquals(PageDensityFormat.COMPACT, preferences.prefs.format)
    }

    @Test
    fun format_should_StayComfortable_When_NeverChosen() {
        val settings = MemorySettings()
        assertEquals(PageDensityFormat.COMFORTABLE, DensityPreferences(settings).prefs.format)
        assertEquals(emptyMap(), settings.store)
    }
}

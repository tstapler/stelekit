// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import dev.stapler.stelekit.platform.Settings
import dev.stapler.stelekit.ui.density.DensityContext
import dev.stapler.stelekit.ui.density.DensityController
import dev.stapler.stelekit.ui.density.LocalDensityContext
import dev.stapler.stelekit.ui.density.LocalDensityController

internal class MemorySettings : Settings {
    val store = mutableMapOf<String, String>()
    override fun getBoolean(key: String, defaultValue: Boolean): Boolean = store[key]?.toBoolean() ?: defaultValue
    override fun putBoolean(key: String, value: Boolean) { store[key] = value.toString() }
    override fun getString(key: String, defaultValue: String): String = store[key] ?: defaultValue
    override fun putString(key: String, value: String) { store[key] = value }
    override fun containsKey(key: String): Boolean = key in store
}

/** The two locals the app shell provides around every page. */
@Composable
internal fun DensityShell(controller: DensityController, content: @Composable () -> Unit) {
    val prefs = controller.preferences.prefs
    CompositionLocalProvider(
        LocalDensityController provides controller,
        LocalDensityContext provides DensityContext(
            format = prefs.format,
            mode = prefs.mode,
            relaxWhileEditing = prefs.relaxWhileEditing,
        ),
        content = content,
    )
}

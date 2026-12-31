// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.density

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.stapler.stelekit.logging.Logger
import dev.stapler.stelekit.platform.Settings
import kotlin.coroutines.cancellation.CancellationException

const val PAGE_DENSITY_FORMAT_KEY = "page_density_format"
const val PAGE_DENSITY_RELAX_ON_EDIT_KEY = "page_density_relax_on_edit"
const val PAGE_DENSITY_TAP_TO_EDIT_KEY = "page_density_tap_to_edit"
const val PAGE_DENSITY_MODE_KEY = "page_density_mode"

val PageDensityFormat.label: String
    get() = when (this) {
        PageDensityFormat.COMFORTABLE -> "Comfortable"
        PageDensityFormat.COMPACT -> "Compact"
        PageDensityFormat.TIGHT_ON_POINTER -> "Compact with mouse"
        PageDensityFormat.HIDDEN_HANDLE -> "Compact, no handle"
    }

data class DensityPrefs(
    val format: PageDensityFormat = PageDensityFormat.COMFORTABLE,
    val relaxWhileEditing: Boolean = true,
    val tapToEdit: Boolean = true,
    val mode: InteractionMode = InteractionMode.READING,
)

private val logger = Logger("PageDensity")

private fun <T : Enum<T>> Settings.enumOrDefault(key: String, entries: List<T>, default: T): T {
    val stored = getString(key, "")
    return entries.firstOrNull { it.name.lowercase() == stored } ?: default
}

private fun Settings.densityPrefs(): DensityPrefs = DensityPrefs(
    format = enumOrDefault(PAGE_DENSITY_FORMAT_KEY, PageDensityFormat.entries, PageDensityFormat.COMFORTABLE),
    relaxWhileEditing = getBoolean(PAGE_DENSITY_RELAX_ON_EDIT_KEY, true),
    tapToEdit = getBoolean(PAGE_DENSITY_TAP_TO_EDIT_KEY, true),
    mode = enumOrDefault(PAGE_DENSITY_MODE_KEY, InteractionMode.entries, InteractionMode.READING),
)

/** Observable, per-device, persisted density choice; a change repaints open pages without a restart. */
class DensityPreferences(private val settings: Settings?) {
    var prefs: DensityPrefs by mutableStateOf(settings?.densityPrefs() ?: DensityPrefs())
        private set

    fun update(transform: (DensityPrefs) -> DensityPrefs) {
        prefs = transform(prefs)
        try {
            settings?.run {
                putString(PAGE_DENSITY_FORMAT_KEY, prefs.format.name.lowercase())
                putBoolean(PAGE_DENSITY_RELAX_ON_EDIT_KEY, prefs.relaxWhileEditing)
                putBoolean(PAGE_DENSITY_TAP_TO_EDIT_KEY, prefs.tapToEdit)
                putString(PAGE_DENSITY_MODE_KEY, prefs.mode.name.lowercase())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.error("Could not save page density; it holds for this session: ${e.message}")
        }
    }
}

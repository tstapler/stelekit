// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.density

import androidx.compose.runtime.compositionLocalOf
import dev.stapler.stelekit.logging.Logger
import dev.stapler.stelekit.platform.Settings

/** Where a density change was asked for. */
enum class DensityTrigger { SETTINGS, TOP_BAR, COMMAND_PALETTE }

private const val HIDDEN_EXPLAINED_KEY = "page_density_hidden_explained"
internal const val HIDDEN_HANDLE_EXPLANATION =
    "Drag handles are hidden. Reorder with the up and down arrows in the block toolbar."

private val logger = Logger("PageDensity")

/**
 * The one place a density change goes through, one per app: it holds the preferences, keeps each open
 * page's place ([DensityAnchor]) and postpones a change while a pointer gesture runs.
 */
class DensityController(
    private val settings: Settings?,
    private val notify: (String) -> Unit = {},
) {
    val preferences = DensityPreferences(settings)

    private val anchors = mutableListOf<DensityAnchor>()
    private val gestures = mutableSetOf<Any>()
    private val pending = mutableListOf<Pair<DensityTrigger, (DensityPrefs) -> DensityPrefs>>()

    fun register(anchor: DensityAnchor) {
        anchors += anchor
    }

    fun unregister(anchor: DensityAnchor) {
        anchors -= anchor
    }

    /** Metrics must not change until [release]: the pointer is aimed at rows as they are now. */
    fun hold(gesture: Any) {
        gestures += gesture
    }

    fun release(gesture: Any) {
        if (!gestures.remove(gesture) || gestures.isNotEmpty()) return
        val queued = pending.toList()
        pending.clear()
        queued.forEach { (trigger, transform) -> apply(trigger, transform) }
    }

    fun requestFormat(format: PageDensityFormat, trigger: DensityTrigger) =
        requestDensityChange(trigger) { it.copy(format = format) }

    fun requestDensityChange(trigger: DensityTrigger, transform: (DensityPrefs) -> DensityPrefs) {
        if (gestures.isNotEmpty()) pending += trigger to transform else apply(trigger, transform)
    }

    private fun apply(trigger: DensityTrigger, transform: (DensityPrefs) -> DensityPrefs) {
        val old = preferences.prefs
        val new = transform(old)
        if (new == old) return
        anchors.forEach { it.capture() }
        preferences.update { new }
        logger.info(
            "format ${old.format} -> ${new.format}, mode ${old.mode} -> ${new.mode} (${trigger.name.lowercase()})",
        )
        explainHiddenHandle(new.format, trigger)
    }

    /** Settings describes it beside the choice; a quick switch says it once. */
    private fun explainHiddenHandle(format: PageDensityFormat, trigger: DensityTrigger) {
        if (format != PageDensityFormat.HIDDEN_HANDLE || trigger == DensityTrigger.SETTINGS) return
        if (settings?.getBoolean(HIDDEN_EXPLAINED_KEY, false) == true) return
        settings?.putBoolean(HIDDEN_EXPLAINED_KEY, true)
        notify(HIDDEN_HANDLE_EXPLANATION)
    }
}

/** Null outside the app shell (previews, isolated screen tests): pages then neither anchor nor freeze. */
@Suppress("CompositionLocalAllowlist") // set once by GraphContentActiveShell; threading it would touch every page screen
val LocalDensityController = compositionLocalOf<DensityController?> { null }

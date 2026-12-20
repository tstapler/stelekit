package dev.stapler.stelekit.ui.sketch.v2

import dev.stapler.stelekit.sketch.v2.runtime.persist.SheetSaverConfig

/**
 * For tests that capture the editor. Autosave runs half a second after an edit on a real dispatcher, so with it on, the
 * save indicator in a picture depends on how fast the test ran.
 */
internal fun heldAutosave() = SheetSaverConfig(debounceMs = Long.MAX_VALUE / 4)

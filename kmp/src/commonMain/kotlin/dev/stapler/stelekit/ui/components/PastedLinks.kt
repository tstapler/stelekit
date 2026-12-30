// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import dev.stapler.stelekit.export.TrackingParamStripper

/** Asks the "Remove tracking from links" setting at the moment of a paste, so a change applies to the next one. */
@Suppress("CompositionLocalAllowlist") // set once by GraphContentActiveShell; threading it through BlockList/BlockItem would touch every page screen
val LocalStripsLinkTracking = staticCompositionLocalOf<() -> Boolean> { { true } }

/**
 * [new] with tracking parameters removed from the links it adds to [old], and the caret kept behind the pasted text.
 * An IME composition is returned as is: rewriting it would reset the keyboard, and a paste never composes.
 * With [enabled] off a paste comes in untouched; it is asked only when there is something to remove.
 */
fun withCleanPastedLinks(old: TextFieldValue, new: TextFieldValue, enabled: () -> Boolean): TextFieldValue {
    if (new.composition != null) return new
    val cleaned = TrackingParamStripper.stripInsertedLinks(old.text, new.text)
    if (cleaned == new.text || !enabled()) return new
    val afterCaret = new.text.length - new.selection.max
    return TextFieldValue(cleaned, TextRange((cleaned.length - afterCaret).coerceAtLeast(0)))
}

/** A text field's value and change handler, for a field whose text lives in a `String` state. */
class PasteCleaningField(val value: TextFieldValue, val onValueChange: (TextFieldValue) -> Unit)

/**
 * Lets a `String`-backed text field clean pasted links. It holds the selection the way the `String` overload of a
 * Compose text field does, because cleaning the text behind that overload would leave the caret where the longer,
 * uncleaned text ended.
 */
@Composable
fun rememberPasteCleaningField(
    text: String,
    enabled: () -> Boolean = LocalStripsLinkTracking.current,
    onTextChange: (String) -> Unit,
): PasteCleaningField {
    var held by remember { mutableStateOf(TextFieldValue()) }
    val value = held.copy(text = text)
    return PasteCleaningField(value) { raw ->
        val cleaned = withCleanPastedLinks(value, raw, enabled)
        held = cleaned
        if (cleaned.text != text) onTextChange(cleaned.text)
    }
}

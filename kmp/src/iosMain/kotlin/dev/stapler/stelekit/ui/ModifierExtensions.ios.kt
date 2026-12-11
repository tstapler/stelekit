package dev.stapler.stelekit.ui

import androidx.compose.ui.Modifier

actual fun Modifier.platformNavigationInput(
    onBack: () -> Unit,
    onForward: () -> Unit
): Modifier = this

// Touch, as on Android.
actual fun useLongPressForDrag(): Boolean = true

actual fun useLongPressToSelectBlock(): Boolean = false

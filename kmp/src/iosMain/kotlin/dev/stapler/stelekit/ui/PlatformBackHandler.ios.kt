package dev.stapler.stelekit.ui

import androidx.compose.runtime.Composable

// iOS has no system back button.
@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) = Unit

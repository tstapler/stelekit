package dev.stapler.stelekit.ui

import androidx.compose.runtime.Composable

// Stub: no iOS bottom bar yet; navigation is through the sidebar.
@Composable
actual fun PlatformBottomBar(
    currentScreen: Screen,
    onNavigate: (Screen) -> Unit,
    onSearch: () -> Unit,
    onToggleSidebar: () -> Unit,
    isLeftHanded: Boolean,
    voiceCaptureButton: @Composable () -> Unit,
) = Unit

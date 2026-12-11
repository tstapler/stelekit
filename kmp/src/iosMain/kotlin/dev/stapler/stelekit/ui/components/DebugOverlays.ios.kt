package dev.stapler.stelekit.ui.components

import androidx.compose.runtime.Composable
import dev.stapler.stelekit.performance.DebugMenuState
import dev.stapler.stelekit.performance.FrameMetric
import kotlinx.coroutines.flow.StateFlow

// The debug menu and frame-time overlay are not available on iOS yet.
@Composable
actual fun DebugMenuOverlay(
    state: DebugMenuState,
    onStateChange: (DebugMenuState) -> Unit,
    onExportBugReport: () -> Unit,
    onDismiss: () -> Unit
) = Unit

@Composable
actual fun PlatformFrameTimeOverlay(isEnabled: Boolean, frameMetric: StateFlow<FrameMetric>) = Unit

@Composable
actual fun SearchDialogWindowEffect() = Unit

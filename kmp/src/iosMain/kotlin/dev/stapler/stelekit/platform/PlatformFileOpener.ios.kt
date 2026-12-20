package dev.stapler.stelekit.platform

import androidx.compose.runtime.Composable

// Stub: opening a file needs a UIDocumentInteractionController presented by the host app.
private object NoopIosFileOpener : PlatformFileOpener {
    override suspend fun openFile(absolutePath: String, mimeType: String) = Unit
}

@Composable
actual fun rememberPlatformFileOpener(): PlatformFileOpener = NoopIosFileOpener

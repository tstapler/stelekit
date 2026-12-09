package dev.stapler.stelekit.ui.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import arrow.core.left
import dev.stapler.stelekit.platform.Settings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import dev.stapler.stelekit.repository.LibraryRepository

/**
 * Keeps one [LibraryViewModel] alive across navigation so filters, search and scroll position survive Back
 * from the editor or detail (LD-4). Owned by the router; closed when the router leaves composition.
 */
class LibrarySession(
    private val repository: LibraryRepository,
    private val settings: Settings?,
    private val fileExists: ((String) -> Boolean)? = null,
    private val deleteAsset: (suspend (String) -> arrow.core.Either<dev.stapler.stelekit.error.DomainError, Unit>)? = null,
    private val indexProgress: kotlinx.coroutines.flow.StateFlow<dev.stapler.stelekit.asset.AssetIndexProgress>? = null,
) {
    private var viewModel: LibraryViewModel? = null

    fun viewModel(): LibraryViewModel =
        viewModel ?: LibraryViewModel(repository, settings, fileExists = fileExists, deleteAsset = deleteAsset, indexProgress = indexProgress).also { viewModel = it }

    fun close() {
        viewModel?.close()
        viewModel = null
    }
}

/** Router entry for `Screen.Library`: applies the entry-point filter, refreshes on re-entry, wires navigation. */
@Composable
fun LibraryRoute(
    session: LibrarySession,
    screen: dev.stapler.stelekit.ui.Screen.Library,
    onboarding: LibraryOnboardingState,
    onOpenAnnotationEditor: (String) -> Unit,
    onOpenAsset: (String) -> Unit,
    onLibraryOpen: () -> Unit,
    onDismissTip: () -> Unit,
    onDismissNotice: () -> Unit,
    onAddPhoto: (() -> Unit)?,
    onCopyLink: (String) -> Unit = {},
    onAnnotate: (suspend (LibraryItem) -> arrow.core.Either<dev.stapler.stelekit.ui.annotate.OpenForAnnotationError, String>)? = null,
) {
    val viewModel = remember(session) { session.viewModel() }
    val currentOnLibraryOpen by rememberUpdatedState(onLibraryOpen)
    LaunchedEffect(screen) {
        viewModel.applyEntryPoint(screen.initialFilter, screen.initialSearch)
        viewModel.reload()
        currentOnLibraryOpen()
    }
    LibraryScreen(
        viewModel = viewModel,
        onOpenAnnotationEditor = onOpenAnnotationEditor,
        onOpenAsset = onOpenAsset,
        onboarding = onboarding,
        onDismissTip = onDismissTip,
        onDismissNotice = onDismissNotice,
        onShowAnnotations = { viewModel.applyEntryPoint(LibraryFilter.Annotated, null) },
        onAddPhoto = onAddPhoto,
        onCopyLink = onCopyLink,
        onAnnotate = onAnnotate,
    )
}

/**
 * The Library's delete action: removes the file, then its asset row (through the write actor, or directly
 * where none exists). A file that cannot be removed keeps the row, or the next scan would bring it back.
 */
@OptIn(dev.stapler.stelekit.repository.DirectRepositoryWrite::class)
fun libraryAssetDeleter(
    assets: dev.stapler.stelekit.repository.AssetRepository,
    actor: dev.stapler.stelekit.db.DatabaseWriteActor?,
    fileSystem: dev.stapler.stelekit.platform.FileSystem? = null,
    graphRoot: String? = null,
): suspend (String) -> arrow.core.Either<dev.stapler.stelekit.error.DomainError, Unit> = { id ->
    val uuid = dev.stapler.stelekit.asset.AssetUuid(id)
    // Only a file inside the graph's own assets/ folder is ever deleted from disk, judged by its path, not by a row field.
    val path = if (fileSystem == null || graphRoot == null) null else assets.getAssetByUuid(uuid).first().getOrNull()
        ?.filePath?.takeIf { it.startsWith("$graphRoot/assets/") && ".." !in it.split('/', '\\') }
    val stuck = path != null && fileSystem != null &&
        withContext(dev.stapler.stelekit.coroutines.PlatformDispatcher.IO) { fileSystem.fileExists(path) && !fileSystem.deleteFile(path) }
    if (stuck) {
        dev.stapler.stelekit.error.DomainError.FileSystemError.DeleteFailed(path.orEmpty(), "could not delete the file").left()
    } else if (actor != null) actor.execute { assets.deleteAsset(uuid) } else assets.deleteAsset(uuid)
}

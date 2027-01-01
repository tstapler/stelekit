package dev.stapler.stelekit.ui

import dev.stapler.stelekit.db.BacklinkRenamer
import dev.stapler.stelekit.db.ConflictMarkerDetector
import dev.stapler.stelekit.db.DatabaseWriteActor
import dev.stapler.stelekit.db.clearLastNotesPath
import dev.stapler.stelekit.db.lastNotesPath
import dev.stapler.stelekit.db.DiskConflictBlockMatcher
import dev.stapler.stelekit.db.GraphLoader
import dev.stapler.stelekit.db.GraphLoaderPort
import dev.stapler.stelekit.db.GraphWriterPort
import dev.stapler.stelekit.vault.VaultManager
import dev.stapler.stelekit.db.RenameResult
import dev.stapler.stelekit.db.UndoManager
import arrow.core.Either
import dev.stapler.stelekit.error.DomainError
import dev.stapler.stelekit.sections.SectionState
import dev.stapler.stelekit.export.ClipboardProvider
import dev.stapler.stelekit.export.ExportService
import dev.stapler.stelekit.platform.google.GoogleAuthManager
import dev.stapler.stelekit.git.GitSyncService
import dev.stapler.stelekit.git.detailsTarget
import dev.stapler.stelekit.git.model.GitConfig
import dev.stapler.stelekit.git.model.SyncState
import dev.stapler.stelekit.logging.Logger
import dev.stapler.stelekit.model.BlockUuid
import dev.stapler.stelekit.model.FilePath
import dev.stapler.stelekit.model.ImageAnnotationUuid
import dev.stapler.stelekit.model.PageName
import dev.stapler.stelekit.model.PageUuid
import dev.stapler.stelekit.outliner.BlockSorter
import dev.stapler.stelekit.parser.MarkdownParser
import dev.stapler.stelekit.repository.DirectRepositoryWrite
import dev.stapler.stelekit.model.Block
import dev.stapler.stelekit.model.Page
import dev.stapler.stelekit.model.SectionId
import dev.stapler.stelekit.platform.FileSystem
import dev.stapler.stelekit.projectbridge.PostSyncProjectCoordinator
import dev.stapler.stelekit.platform.Settings
import dev.stapler.stelekit.platform.stripsLinkTracking
import dev.stapler.stelekit.repository.BlockRepository
import dev.stapler.stelekit.repository.JournalService
import dev.stapler.stelekit.repository.SearchRepository
import dev.stapler.stelekit.repository.DataType
import dev.stapler.stelekit.repository.SearchScope
import dev.stapler.stelekit.repository.SearchRequest
import dev.stapler.stelekit.repository.PageRepository
import dev.stapler.stelekit.ui.i18n.I18n
import dev.stapler.stelekit.ui.i18n.Language
import dev.stapler.stelekit.ui.library.LibraryFilter
import dev.stapler.stelekit.ui.library.LibraryOnboardingState
import dev.stapler.stelekit.ui.library.LibraryOnboardingStore
import dev.stapler.stelekit.ui.nav.LegacyScreenAlias
import dev.stapler.stelekit.ui.nav.NavCommands
import dev.stapler.stelekit.ui.theme.StelekitThemeMode
import dev.stapler.stelekit.editor.commands.CommandContext
import dev.stapler.stelekit.ui.density.label
import dev.stapler.stelekit.editor.commands.EditorCommand
import dev.stapler.stelekit.editor.commands.CommandResult
import dev.stapler.stelekit.domain.AhoCorasickMatcher
import dev.stapler.stelekit.domain.PageNameIndex
import dev.stapler.stelekit.ui.components.ShortcutTable
import dev.stapler.stelekit.ui.screens.FormatAction
import dev.stapler.stelekit.ui.screens.SearchResultItem
import dev.stapler.stelekit.ui.state.BlockStateManager
import dev.stapler.stelekit.coroutines.PlatformDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlin.time.Clock
import kotlin.time.measureTime
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.cancel
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import dev.stapler.stelekit.sections.getSectionStates
import dev.stapler.stelekit.util.FileUtils
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import dev.stapler.stelekit.model.EffectiveNotesPath
import dev.stapler.stelekit.ui.sketch.v2.migration.sketchSettingsPorts as bridgeSketchSettingsPorts
import dev.stapler.stelekit.ui.sketch.v2.v2EditorDeps as bridgeV2EditorDeps

sealed class IndexingState {
    object Idle : IndexingState()
    data class InProgress(val message: String) : IndexingState()
    object Complete : IndexingState()
}

/**
 * Main application ViewModel orchestrating graph operations and UI state.
 * Updated to use UUID-native storage.
 *
 * Direct repository writes in this class are user-triggered (conflict resolution, page creation)
 * and not concurrent with the parallel graph loading that causes SQLITE_BUSY. The opt-in is
 * intentional; new writes should prefer going through [writeActor] where possible.
 */
class StelekitViewModel(
    deps: StelekitViewModelDependencies,
) : dev.stapler.stelekit.ui.components.ShareDialogHost, dev.stapler.stelekit.ui.screens.PageViewHost {
    private val fileSystem: FileSystem = deps.fileSystem
    private val pageRepository: PageRepository = deps.pageRepository
    private val blockRepository: BlockRepository = deps.blockRepository
    private val searchRepository: SearchRepository = deps.searchRepository
    private val graphLoader: GraphLoaderPort = deps.graphLoader
    private val graphWriter: GraphWriterPort = deps.graphWriter
    private val platformSettings: Settings = deps.platformSettings

    private val libraryOnboardingStore = LibraryOnboardingStore(platformSettings)
    private val _libraryOnboarding = MutableStateFlow(
        libraryOnboardingStore.load(
            graphRegistered = try {
                platformSettings.lastNotesPath() != null || platformSettings.getBoolean("onboardingCompleted", false)
            } catch (_: Exception) {
                false
            },
        ),
    )

    /** One-time Library tip / upgrade notice / "New" badge state (plan D.9). */
    val libraryOnboarding: StateFlow<LibraryOnboardingState> = _libraryOnboarding.asStateFlow()

    fun setMoreSheetOpen(open: Boolean) {
        _uiState.update { if (it.moreSheetOpen == open) it else it.copy(moreSheetOpen = open) }
    }

    fun onLibraryOpened() = updateLibraryOnboarding { it.onLibraryOpened() }
    fun dismissLibraryTip() = updateLibraryOnboarding { it.dismissTip() }
    fun dismissUpgradeNotice() = updateLibraryOnboarding { it.dismissNotice() }

    private fun updateLibraryOnboarding(transform: (LibraryOnboardingState) -> LibraryOnboardingState) {
        val next = transform(_libraryOnboarding.value)
        if (next == _libraryOnboarding.value) return
        _libraryOnboarding.value = next
        libraryOnboardingStore.save(next)
    }
    private val notificationManager: NotificationManager? = deps.notificationManager
    private val journalService: JournalService =
        deps.journalService ?: JournalService(deps.pageRepository, deps.blockRepository)
    private val blockStateManager: BlockStateManager? = deps.blockStateManager
    private val writeActor: DatabaseWriteActor? = deps.writeActor
    private val undoManager: UndoManager? = deps.undoManager
    private val exportService: ExportService? = deps.exportService
    private val histogramWriter: dev.stapler.stelekit.performance.HistogramWriter? = deps.histogramWriter
    private val bugReportBuilder: dev.stapler.stelekit.performance.BugReportBuilder? = deps.bugReportBuilder
    private val debugFlagRepository: dev.stapler.stelekit.performance.DebugFlagRepository? = deps.debugFlagRepository
    private val activeGitSyncService: StateFlow<GitSyncService?> = deps.activeGitSyncService
    private val localChangesCountFlow: StateFlow<Int>? = deps.localChangesCountFlow
    private val activeGraphIdProvider: () -> String? = deps.activeGraphIdProvider
    private val onDismissGitDetection: (suspend (graphId: String) -> Unit)? = deps.onDismissGitDetection
    private val onDismissBrowserOnlySyncBanner: (suspend (graphId: String) -> Unit)? = deps.onDismissBrowserOnlySyncBanner
    private val onDismissContentMismatchBanner: (suspend (graphId: String) -> Unit)? = deps.onDismissContentMismatchBanner
    private val onSectionsLoaded = deps.onSectionsLoaded
    private val spanEmitter = dev.stapler.stelekit.performance.SpanEmitter(deps.ringBuffer)
    // ── LLM approval-gated edit workflow (Epic 7) ──────────────────────────────
    private val llmSuggestionInbox: dev.stapler.stelekit.llm.LlmSuggestionInbox =
        deps.llmSuggestionInbox ?: dev.stapler.stelekit.llm.LlmSuggestionInbox()
    private val llmSuggestionWriter: dev.stapler.stelekit.llm.LlmSuggestionWriter =
        deps.llmSuggestionWriter ?: dev.stapler.stelekit.llm.LlmSuggestionWriter(
            pageRepository, blockRepository, graphWriter,
            editBlock = deps.blockStateManager?.let { it::replaceContentIfUnchanged },
        )
    // Default scope owns its lifecycle; callers in remember{} must not pass rememberCoroutineScope()
    // which is cancelled when the composable leaves composition. Tests inject a TestCoroutineScope.
    //
    // The CoroutineExceptionHandler is the last line of defense for every coroutine launched on
    // this scope (standing collectors, fire-and-forget launches, stateIn upstreams). Without it,
    // an OutOfMemoryError — which under heap pressure is thrown in whichever coroutine allocates
    // next, not necessarily the one doing the heavy work — reaches the platform default handler.
    // On Android that kills the process ("SteleKit keeps stopping"); on desktop it merely prints,
    // which is why large-graph crashes reproduced only on Android. Surface as fatalError instead
    // so the user gets the recoverable error screen.
    private val scope = CoroutineScope(
        deps.scope.coroutineContext + CoroutineExceptionHandler { _, e ->
            if (e !is CancellationException) {
                logger.error("Uncaught Throwable in ViewModel coroutine — ${e::class.simpleName}: ${e.message}")
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        fatalError = "${e::class.simpleName ?: "UnknownError"}: ${sanitizeErrorMessage(e.message)}"
                    )
                }
            }
        }
    )
    private val recentMutex = Mutex()
    private val logger = Logger("StelekitViewModel")
    private val markdownParser = MarkdownParser()

    /**
     * Parses [diskContent] and matches it back to [targetUuid]'s position among [localBlocks],
     * degrading to `null` on any parse failure rather than propagating — [MarkdownParser.parsePage]
     * rethrows on malformed content by design, and an uncaught exception here would either kill
     * the standing `observeExternalFileChanges()` collector for the rest of the session, or
     * surface a full-screen fatal error from a one-shot `scope.launch`, both of which directly
     * contradict this dialog's anxiety-reduction goal. `null` is treated identically to a
     * structural no-match by the dialog's existing fallback copy.
     */
    private fun tryMatchDiskBlockContent(localBlocks: List<Block>, targetUuid: String, diskContent: String): String? =
        try {
            DiskConflictBlockMatcher.matchDiskBlockContent(localBlocks, targetUuid, markdownParser.parsePage(diskContent).blocks)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn("Failed to parse disk content for block-scoped conflict preview: ${e.message}")
            null
        }

    /** Marks [filePath]'s deferred conflict as resolved — called from the tail of each resolver. */
    private fun clearPendingConflict(filePath: String) {
        _uiState.update { it.copy(pendingConflicts = it.pendingConflicts - filePath) }
    }

    /**
     * Drops any [PendingConflict] whose file path is no longer present in [livePaths].
     *
     * Deleting or renaming a page in-app already clears its entry directly (see
     * [bulkDeletePages], [renamePage]), but pages can also disappear or move via paths this
     * ViewModel doesn't observe directly — an external git pull/merge reconciled by
     * `GraphLoader`, for instance. Without this, a stale key lingers in `pendingConflicts`
     * forever (nothing else ever removes it), so the sidebar/All Pages conflict count drifts
     * from reality: it reports N conflicts while the filtered list renders empty because no
     * live page's `filePath` matches the stale key. Called whenever a full-graph page snapshot
     * is available (see `AllPagesViewModel.allFilePaths`) so the comparison is against a
     * complete — not partially-loaded — set of live paths.
     */
    fun reconcilePendingConflicts(livePaths: Set<String>) {
        _uiState.update { state ->
            val stale = state.pendingConflicts.keys - livePaths
            if (stale.isEmpty()) state else state.copy(pendingConflicts = state.pendingConflicts - stale)
        }
    }

    private fun sanitizeErrorMessage(message: String?): String =
        message
            ?.replace(Regex("/[^\\s,;:]+"), "<path>")
            ?.replace(Regex("[A-Za-z]:\\\\[^\\s,;:]*"), "<path>")
            ?.take(200) ?: "unknown"

    /**
     * Platform-provided callback that opens the image picker and attaches the selected image
     * to the currently editing block. Registered by the host composable (App.kt) once the
     * attachment service is wired. Null when no attachment service is available.
     */
    private var attachImageCallback: (() -> Unit)? = null

    /**
     * Registers the platform callback for attaching images from the command palette.
     * Called from App.kt after the attachment service is set up.
     */
    fun registerAttachImageCallback(callback: (() -> Unit)?) {
        attachImageCallback = callback
        updateCommands()
    }

    // --- Undo / Redo ---
    private val _falseFlow = MutableStateFlow(false)

    /** True when there is at least one undoable operation in the current session. */
    val canUndo: StateFlow<Boolean> = undoManager?.canUndo ?: _falseFlow.asStateFlow()

    /** True when there is at least one redoable operation in the current session. */
    val canRedo: StateFlow<Boolean> = undoManager?.canRedo ?: _falseFlow.asStateFlow()

    /** Undo the most recent block mutation (or batch). No-op when there is nothing to undo. */
    fun undo() {
        val manager = undoManager ?: return
        scope.launch { manager.undo() }
    }

    /** Redo the most recently undone operation. No-op when there is nothing to redo. */
    fun redo() {
        val manager = undoManager ?: return
        scope.launch { manager.redo() }
    }

    // --- Git Sync ---
    // NOTE: gitSyncCoordinator itself (and the syncState/gitLastSyncAt forwarding properties that
    // read off it) is declared further below, after _uiState — its constructor needs _uiState to
    // already be initialized (Kotlin property initializers run in textual declaration order; see
    // LlmSuggestionCoordinator's Phase 2 note on this same gotcha). The function forwarders below
    // only reference the gitSyncCoordinator field from inside a method body, which Kotlin resolves
    // at call time rather than at declaration time, so they have no such ordering constraint.

    /** Triggers a full sync (commit → fetch → merge → push) on the active graph. */
    fun triggerSync() = gitSyncCoordinator.triggerSync()
    fun retrySyncNow() = gitSyncCoordinator.safety.retryNow()
    fun removeSyncLockFile() = gitSyncCoordinator.safety.removeLockFile()
    val syncEvents: kotlinx.coroutines.flow.SharedFlow<SyncUiEvent> get() = gitSyncCoordinator.syncEvents
    fun openBranchRepair() = _uiState.update { it.copy(branchRepairVisible = true) }
    fun dismissBranchRepair() = _uiState.update { it.copy(branchRepairVisible = false) }
    fun openFirstSyncReview() = _uiState.update { it.copy(firstSyncReviewVisible = true, branchRepairVisible = false) }
    /** Settings' "Review first sync" button: closes Settings, then opens the review. */
    fun reviewFirstSyncFromSettings() {
        setSettingsVisible(false)
        openFirstSyncReview()
    }
    fun dismissFirstSyncReview() = _uiState.update { it.copy(firstSyncReviewVisible = false) }

    /** Badge tap / review `Open details`: opens whichever sheet explains the current sync problem. */
    fun openSyncDetails() = gitSyncCoordinator.safety.openSyncDetails()

    /** Banner Review and notification taps: opens the review or status surface; never starts a sync. */
    fun openSyncDestination(destination: dev.stapler.stelekit.git.NotificationDestination) {
        when (destination) {
            is dev.stapler.stelekit.git.NotificationDestination.FirstSyncReview -> openFirstSyncReview()
            // A conflict or unfinished merge is why the updates are still waiting: open its resolver, not a dead-end sheet.
            is dev.stapler.stelekit.git.NotificationDestination.SyncStatusSheet ->
                if (syncState.value.detailsTarget() != dev.stapler.stelekit.git.SyncDetailsTarget.None) openSyncDetails() else openSyncStatusSheet()
            is dev.stapler.stelekit.git.NotificationDestination.CurrentGraphSheet -> openSyncStatusSheet(destination.notice)
            is dev.stapler.stelekit.git.NotificationDestination.UpToDate -> Unit
        }
    }

    /** The sync chip, Settings' "View sync status" and sync destinations open this; it never starts a sync. */
    fun openSyncStatusSheet(notice: String? = null) =
        _uiState.update { it.copy(syncStatusSheetVisible = true, syncStatusNotice = notice) }
    fun dismissSyncStatusSheet() = _uiState.update { it.copy(syncStatusSheetVisible = false, syncStatusNotice = null) }

    /** Settings' "View sync status": closes Settings, then opens the sheet. */
    fun openSyncStatusFromSettings() {
        setSettingsVisible(false)
        openSyncStatusSheet()
    }

    /** The sheet's "Open sync settings": closes the sheet, then opens Settings. */
    fun openSyncSettingsFromStatusSheet() {
        dismissSyncStatusSheet()
        setSettingsVisible(true)
    }
    fun dismissRepairNeeded() = gitSyncCoordinator.safety.dismissRepairNeeded()
    fun dismissMassChangeConfirm() = gitSyncCoordinator.safety.dismissMassChangeConfirm()
    fun abortInterruptedMerge() = gitSyncCoordinator.safety.abortInterruptedMerge()
    val abortPrompt: StateFlow<dev.stapler.stelekit.git.AbortPreservation?> get() = gitSyncCoordinator.safety.abortPrompt
    fun answerAbortPrompt(confirmed: Boolean) = gitSyncCoordinator.safety.answerAbortPrompt(confirmed)
    suspend fun abortMergeConfirmed(service: dev.stapler.stelekit.git.GitSyncService, graphId: String) =
        gitSyncCoordinator.safety.abortMerge(service, graphId)
    fun confirmMassChangeSync() = gitSyncCoordinator.safety.confirmMassChangeSync()

    /** Triggers a fetch-only check for remote changes on the active graph. */
    fun triggerFetchOnly() = gitSyncCoordinator.triggerFetchOnly()

    /** Reflects the active graph's real [dev.stapler.stelekit.git.GitConfigRepository] state (or `null`) into [AppState.gitConfig] — this field previously had no writer at all. */
    fun setGitConfig(config: GitConfig?) = gitSyncCoordinator.setGitConfig(config)

    /** Opens the git setup wizard. */
    fun openGitSetup() = gitSyncCoordinator.openGitSetup()

    /** Dismisses the git setup wizard. */
    fun dismissGitSetup() = gitSyncCoordinator.dismissGitSetup()

    /** Opens the git setup wizard pre-navigated to Step 3 (credentials). */
    fun openGitSetupForCredentials() = gitSyncCoordinator.openGitSetupForCredentials()

    /** Opens the git setup wizard in clone-from-URL mode (pre-selects clone, starts at step 2). */
    fun openGitSetupForClone() = gitSyncCoordinator.openGitSetupForClone()

    /** Opens the git setup wizard pre-navigated to Step 5 (test connection/retry) — the
     * notification-tap deep link a stuck/failed sync's [dev.stapler.stelekit.git.GitCloneWorker]
     * notification targets (Story 4.1.5). */
    fun openGitSetupForRetry() {
        _uiState.update { it.copy(gitSetupVisible = true, gitSetupInitialStep = 5) }
    }

    /** Dismisses the conflict resolution screen. */
    fun dismissConflictResolution() = gitSyncCoordinator.dismissConflictResolution()

    /** Opens the full-screen line-diff view for the current disk conflict. */
    fun showDiskConflictFullView() = gitSyncCoordinator.showDiskConflictFullView()

    /** Closes the full-screen line-diff view, returning to the still-open DiskConflictDialog. */
    fun hideDiskConflictFullView() = gitSyncCoordinator.hideDiskConflictFullView()

    /** Dismisses the journal merge review screen without applying the merge. */
    fun dismissJournalMergeReview() = gitSyncCoordinator.dismissJournalMergeReview()

    /**
     * Aborts the in-progress git merge and dismisses the review screen.
     * Called when the user dismisses or falls back to manual resolution.
     */
    fun abortJournalMerge() = gitSyncCoordinator.abortJournalMerge()

    /**
     * Applies the user-approved merged content for a journal conflict: writes to disk,
     * marks resolved, commits, reloads, and pushes.
     */
    fun acceptJournalMerge(mergedContent: String) = gitSyncCoordinator.acceptJournalMerge(mergedContent)

    /** Dismisses the git auto-detection banner for the given graph. */
    fun dismissGitDetection(graphId: String) = gitSyncCoordinator.dismissGitDetection(graphId)

    /** Dismisses the "not synced to disk" browser-only-storage banner for the given graph. */
    fun dismissBrowserOnlySyncBanner(graphId: String) = gitSyncCoordinator.dismissBrowserOnlySyncBanner(graphId)

    /** Dismisses the content mismatch detection banner for the given graph. */
    fun dismissContentMismatchBanner(graphId: String) = gitSyncCoordinator.dismissContentMismatchBanner(graphId)

    /** Opens the wiki subdirectory fix dialog. */
    fun openWikiSubdirFixDialog() = gitSyncCoordinator.openWikiSubdirFixDialog()

    /** Dismisses the wiki subdirectory fix dialog. */
    fun dismissWikiSubdirFixDialog() = gitSyncCoordinator.dismissWikiSubdirFixDialog()
    // Track recent pages manually to avoid "recently loaded" issues
    private var recentPageUuids: MutableList<String> = mutableListOf()

    private val recentPagesKey: String
        get() = "recent_pages_${_uiState.value.currentGraphPath.orEmpty()}"

    // Resolved Page objects for the recent-pages list, keyed by UUID and bounded by
    // recentPageUuids (≤20 entries). Replaces the former cachedAllPages field, which
    // pinned the entire pages table (8 000+ Page objects on large graphs) in memory
    // for the lifetime of the ViewModel.
    private val recentPagesByUuid = mutableMapOf<String, Page>()

    // Command system; owns the CommandManager and the block.toggle-todo interception.
    private val commandCoordinator = CommandManagerCoordinator(scope, notificationManager) { blockStateManager }
    
    // Rename orchestrator — coordinates DB updates + disk file rewrites.
    // Lazy so tests that don't exercise rename don't fail on a missing actor at construction time.
    private val backlinkRenamer by lazy {
        BacklinkRenamer(
            pageRepository, blockRepository,
            graphWriter,
            requireNotNull(writeActor) { "writeActor is required for rename operations" }
        )
    }


    // Page-name suggestion index — drives highlight/link suggestion feature
    val pageNameIndex = PageNameIndex(pageRepository, scope)

    /** Pre-built matcher for the current graph's page names. Null until pages are loaded. */
    override val suggestionMatcher: StateFlow<AhoCorasickMatcher?> = pageNameIndex.matcher

    /** Local page names for cross-section link rendering (FR-14). Derived from the autocomplete matcher index. */
    override val localPageNames: StateFlow<Set<String>> = pageNameIndex.matcher
        .map { pageNameIndex.vocabularyNames().toHashSet() }
        .stateIn(scope, SharingStarted.Lazily, emptySet())

    private val _uiState = MutableStateFlow(
        AppState(
            isLoading = true,
            onboardingCompleted = platformSettings.getBoolean("onboardingCompleted", false),
            currentGraphPath = deps.initialGraphPathProvider()?.ifEmpty { null }
                ?: platformSettings.lastNotesPath()?.value,
            isLeftHanded = platformSettings.getBoolean("isLeftHanded", false),
            isLibsqlDriverEnabled = platformSettings.getBoolean("db.libsql.enabled", false),
            mcpServerEnabled = platformSettings.getBoolean("mcp.server.enabled", false),
            defaultSection = SectionId.fromDbString(platformSettings.getString("defaultSection", "")),
            deviceSetupComplete = platformSettings.getBoolean("deviceSetupComplete", false),
            currentSectionStates = platformSettings.getSectionStates(),
        )
    )
    override val uiState: StateFlow<AppState> = _uiState.asStateFlow()

    /** The notes folder of the graph the view model has loaded, or null before one is. */
    val currentNotesPath: EffectiveNotesPath? get() = _uiState.value.currentNotesPath

    // See GitSyncCoordinator's class doc for why syncState/gitLastSyncAt are re-exposed as
    // forwarding properties here, and why it shares _uiState directly rather than owning a
    // separate StateFlow of its own.
    private val gitSyncCoordinator = GitSyncCoordinator(
        activeGitSyncService = activeGitSyncService,
        jobTracker = deps.jobTracker,
        localChangesCountFlow = localChangesCountFlow,
        activeGraphIdProvider = activeGraphIdProvider,
        onDismissGitDetection = onDismissGitDetection,
        onDismissBrowserOnlySyncBanner = onDismissBrowserOnlySyncBanner,
        onDismissContentMismatchBanner = onDismissContentMismatchBanner,
        scope = scope,
        uiState = _uiState,
    )

    /** Forwards to [GitSyncCoordinator.syncState] — read directly by Compose call sites and dedicated tests. */
    val syncState: StateFlow<SyncState> = gitSyncCoordinator.syncState

    /** Forwards to [GitSyncCoordinator.syncStaleness]. */
    val syncStaleness: StateFlow<dev.stapler.stelekit.git.SyncStaleness?> = gitSyncCoordinator.syncStaleness

    /** Forwards to [GitSyncCoordinator.firstSyncReviewPending]. */
    val firstSyncReviewPending: StateFlow<Boolean> = gitSyncCoordinator.firstSyncReviewPending

    /** Forwards to [GitSyncCoordinator.gitLastSyncAt] — read directly by Compose call sites. */
    val gitLastSyncAt: StateFlow<Long?> = gitSyncCoordinator.gitLastSyncAt

    private val projectBridgeDeps = deps.projectBridge

    /** The graph's sidecar store (null where unsupported); the Sketch screen's YAML picker writes through it. */
    fun projectSidecarStore(): dev.stapler.stelekit.projectbridge.ProjectSidecarStore? = projectBridgeDeps?.sidecarStore?.invoke()

    /** The graph's shared per-slug sidecar lock; null where the project bridge is not wired. */
    fun sidecarSlugLock(): dev.stapler.stelekit.projectbridge.SidecarSlugLock? = projectBridgeDeps?.slugLock

    /** Copies a sketch project to another graph; null where the project bridge is not wired. */
    fun sketchCopyHost(): dev.stapler.stelekit.projectbridge.SketchCopyHost? = projectBridgeDeps?.sketchCopy

    /**
     * What the v2 sketch editor needs to open the project's sheet (Story 6.2.0b); null where the project bridge is not wired, so
     * the classic editor opens as before. [touchPresent] selects the 44 dp touch floors.
     */
    fun v2EditorDeps(
        repos: dev.stapler.stelekit.repository.SketchRepositories,
        writeActor: dev.stapler.stelekit.db.DatabaseWriteActor?,
        touchPresent: Boolean = false,
    ): dev.stapler.stelekit.ui.sketch.v2.V2EditorDeps? {
        val device = dev.stapler.stelekit.performance.getDeviceInfo()
        val touchDevice = TOUCH_PLATFORM_NAMES.any { device.platform.contains(it, ignoreCase = true) }
        val keymap = dev.stapler.stelekit.ui.sketch.v2.KeymapEnv(
            isMac = device.osVersion.contains(MAC_OS_NAME, ignoreCase = true),
            isWeb = device.platform.contains(WEB_PLATFORM_NAME, ignoreCase = true),
        )
        val platform = dev.stapler.stelekit.ui.sketch.v2.HostPlatform(
            files = dev.stapler.stelekit.platform.FileSystemSketchFilePort(
                fileSystem,
                web = keymap.isWeb,
                opensSavedFiles = !keymap.isWeb,
                canPickFiles = !device.platform.contains(IOS_PLATFORM_NAME, ignoreCase = true),
            ),
            fileSystem = fileSystem,
            notesDirectory = { _uiState.value.currentNotesPath?.directory() },
            input = projectBridgeDeps?.sketchInput ?: dev.stapler.stelekit.platform.SketchPlatformInput.None,
            edgeTarget = dev.stapler.stelekit.ui.sketch.v2.EdgeTarget.of(device.platform),
            edgePan = dev.stapler.stelekit.sketch.v2.runtime.settings.EdgePanSettings(platformSettings),
            storageStatus = { fileSystem.storageStatus },
            fingerDrawing = dev.stapler.stelekit.sketch.v2.runtime.settings.FingerDrawingSettings(platformSettings),
            lengthFormat = dev.stapler.stelekit.sketch.v2.runtime.settings.LengthFormatSettings(platformSettings),
            snapPrefs = dev.stapler.stelekit.sketch.v2.runtime.settings.SnapPreferences(platformSettings),
            tourProgress = dev.stapler.stelekit.ui.sketch.v2.guide.TourProgress(platformSettings),
            canvasDrop = dev.stapler.stelekit.platform.WebCanvasDrop.host,
        )
        return projectBridgeDeps?.bridgeV2EditorDeps(
            repos, writeActor, activeGraphIdProvider, keymap, touchPresent || touchDevice,
            dev.stapler.stelekit.ui.sketch.v2.OnboardingSequencer(dev.stapler.stelekit.ui.sketch.v2.OnboardingCounters(platformSettings)),
            platform,
        )
    }

    /** The Settings > Sketches controls' ports (mode, signals, browser storage); null where the project bridge keeps no consent records. */
    fun sketchSettingsPorts(): dev.stapler.stelekit.ui.sketch.v2.migration.SketchSettingsPorts? =
        projectBridgeDeps?.bridgeSketchSettingsPorts(activeGraphIdProvider)

    /** The graph's one sheet edit-lease registry; null where the project bridge is not wired. */
    fun sheetLeaseRegistry(): dev.stapler.stelekit.sketch.v2.runtime.session.SheetLeaseRegistry? = projectBridgeDeps?.sheetLeases

    private val postSyncProjectCoordinator = projectBridgeDeps?.let {
        PostSyncProjectCoordinator(it, gitLastSyncAt, { activeGitSyncService.value?.syncState?.value }, activeGraphIdProvider, scope.coroutineContext)
    }

    // See SectionManagementCoordinator's class doc for why this shares _uiState directly rather
    // than owning a separate StateFlow: the fields it owns are pre-existing AppState fields read
    // by Compose call sites across the app.
    private val sectionManagementCoordinator = SectionManagementCoordinator(
        fileSystem = fileSystem,
        graphLoader = graphLoader,
        graphWriter = graphWriter,
        pageRepository = pageRepository,
        writeActor = writeActor,
        platformSettings = platformSettings,
        scope = scope,
        uiState = _uiState,
        onSectionsLoaded = onSectionsLoaded,
        sendSnackbar = { message -> sendSnackbar(message) },
        onJournalPageCreated = { page -> navigateTo(Screen.PageView(page)) },
    )

    // See LlmSuggestionCoordinator's class doc for why this shares _uiState directly rather
    // than owning a separate StateFlow: the fields it owns are pre-existing AppState fields read
    // by Compose call sites across the app.
    private val llmSuggestionCoordinator = LlmSuggestionCoordinator(
        llmSuggestionInbox = llmSuggestionInbox,
        llmSuggestionWriter = llmSuggestionWriter,
        scope = scope,
        uiState = _uiState,
        activeGraphIdProvider = activeGraphIdProvider,
        sendSnackbar = { message -> sendSnackbar(message) },
    )

    // --- LLM approval-gated edit workflow (Epic 7) ---
    // Implementation lives in LlmSuggestionCoordinator (see its class doc and
    // project_plans/stelekit-viewmodel-decomposition/plan.md, Phase 2).

    /** Live pending-suggestion map — exposed for the review screen. */
    val llmSuggestions: StateFlow<Map<String, dev.stapler.stelekit.llm.PendingLlmSuggestion>> =
        llmSuggestionCoordinator.llmSuggestions

    /** Routes a suggestion from TagSuggestionViewModel's scan into the inbox. */
    override fun proposeLlmSuggestion(suggestion: dev.stapler.stelekit.llm.PendingLlmSuggestion) =
        llmSuggestionCoordinator.proposeLlmSuggestion(suggestion)

    /** Dismisses the LLM suggestion review screen without accepting or rejecting anything. */
    fun dismissLlmSuggestionReview() = llmSuggestionCoordinator.dismissLlmSuggestionReview()

    /** Opens the LLM suggestion review screen (sidebar badge / Settings-panel counter tap). */
    fun openLlmSuggestionReviewScreen() = llmSuggestionCoordinator.openLlmSuggestionReviewScreen()

    /** Rejects a pending LLM suggestion. */
    fun rejectLlmSuggestion(id: String) = llmSuggestionCoordinator.rejectLlmSuggestion(id)

    /** Accepts a pending LLM suggestion. */
    fun acceptLlmSuggestion(id: String) = llmSuggestionCoordinator.acceptLlmSuggestion(id)

    /** Opens the LLM provider settings surface ("Settings → AI Providers"). */
    fun openLlmProviderSettings() = llmSuggestionCoordinator.openLlmProviderSettings()

    /** Dismisses the LLM provider settings surface. */
    fun dismissLlmProviderSettings() = llmSuggestionCoordinator.dismissLlmProviderSettings()

    // See ShareExportCoordinator's class doc for why this shares _uiState directly rather than
    // owning a separate StateFlow, and why blockStateManager is passed as a plain dependency
    // rather than a provider lambda.
    private val shareExportCoordinator = ShareExportCoordinator(
        exportService = exportService,
        notificationManager = notificationManager,
        pageRepository = pageRepository,
        blockRepository = blockRepository,
        blockStateManager = blockStateManager,
        scope = scope,
        uiState = _uiState,
        stripsLinkTracking = { platformSettings.stripsLinkTracking() },
    )

    private val _indexingProgress = MutableStateFlow<IndexingState>(IndexingState.Idle)
    val indexingProgress: StateFlow<IndexingState> = _indexingProgress.asStateFlow()

    // Declared above init, which loads: a later initializer would reset it.
    private var loadStarted = false
    private val graphLoadDeferred: () -> Boolean = deps.graphLoadDeferred

    init {
        blockStateManager?.let { graphLoader.setActivePageUuids(it.activePageUuids) }
        blockStateManager?.let { graphLoader.setUnsavedPageUuids(it.dirtyPageUuids) }

        updateCommands()
        gitSyncCoordinator.observeSyncState()
        postSyncProjectCoordinator?.start()
        llmSuggestionCoordinator.observeLlmSuggestions()

        // Initialize graph if path exists
        val path = _uiState.value.currentGraphPath
        val onboarded = _uiState.value.onboardingCompleted
        logger.info("init: graphPath='$path' onboardingCompleted=$onboarded")
        if (path != null && onboarded && !deps.graphLoadDeferred()) {
            loadGraph(path)
        }
        
        // Observe repository changes for favorites and reactive updates
        // Note: For large graphs, we avoid observing getAllPages()
        observeSpecialPages()
    }

    private val pageSize = 50

    private fun cachedGraphPathKey(): String =
        activeGraphIdProvider()?.let { "$CACHED_GRAPH_PATH_KEY:$it" } ?: CACHED_GRAPH_PATH_KEY

    private fun observeSpecialPages() {
        scope.launch {
            // Load recents for the current graph before starting collection
            recentMutex.withLock {
                recentPageUuids = platformSettings.getString(recentPagesKey, "")
                    .split(",")
                    .filter { it.isNotEmpty() }
                    .toMutableList()
            }
            refreshRecentPages()

            // Favorites for the sidebar via the dedicated bounded query. Never collect
            // getAllPages() from a standing observer: every DB write invalidates that query,
            // so during graph import/reconcile the collector re-materializes the entire
            // pages table over and over — on 8 000+ page graphs this causes GC thrash
            // (UI hang) and eventually OutOfMemoryError on Android.
            pageRepository.getFavoritePages().collect { result ->
                val favorites = result.getOrNull() ?: emptyList()
                _uiState.update { it.copy(favoritePages = favorites) }
            }
        }

        // Initial load of regular pages and journals
        loadMoreRegularPages(reset = true)
        loadMoreJournalPages(reset = true)
    }

    /**
     * Re-resolves [recentPageUuids] into Page objects via point lookups (≤10 indexed
     * queries) and publishes them to the UI state. Cheap by construction — never scans
     * the pages table.
     *
     * Snapshots the UUID list under [recentMutex], releases the lock, performs DB work
     * outside the lock to avoid starving [addToRecent], then re-acquires to write results.
     */
    private suspend fun refreshRecentPages() {
        val uuidsToResolve = recentMutex.withLock { recentPageUuids.take(10).toList() }

        val resolved = uuidsToResolve.mapNotNull { uuid ->
            val cached = recentMutex.withLock { recentPagesByUuid[uuid] }
            cached ?: pageRepository.getPageByUuid(PageUuid(uuid)).first().getOrNull()
                ?.also { page -> recentMutex.withLock { recentPagesByUuid[uuid] = page } }
        }

        recentMutex.withLock {
            trimRecentPagesCache()
        }
        _uiState.update { it.copy(recentPages = resolved) }
    }

    private fun trimRecentPagesCache() {
        recentPagesByUuid.keys.retainAll(recentPageUuids.toSet())
    }

    fun loadMoreRegularPages(reset: Boolean = false) {
        if (_uiState.value.isLoadingMorePages) return  // already loading
        val currentOffset = if (reset) 0 else _uiState.value.regularPagesOffset
        if (!reset && !_uiState.value.hasMoreRegularPages) return

        _uiState.update { it.copy(isLoadingMorePages = true) }
        scope.launch {
            pageRepository.getPages(limit = pageSize, offset = currentOffset).first().onRight { newPages ->
                _uiState.update { state ->
                    val updatedList = if (reset) newPages else state.regularPages + newPages
                    state.copy(
                        regularPages = updatedList,
                        regularPagesOffset = currentOffset + newPages.size,
                        hasMoreRegularPages = newPages.size == pageSize,
                        isLoadingMorePages = false
                    )
                }
            }.onLeft {
                _uiState.update { it.copy(isLoadingMorePages = false) }
            }
        }
    }

    fun loadMoreJournalPages(reset: Boolean = false) {
        // Implementation for journals if needed, similar to regular pages
        // Currently JournalsViewModel handles its own pagination, but StelekitViewModel 
        // also has journalPages in AppState for the sidebar/summary.
        scope.launch {
            journalService.getJournalPages(limit = 20, offset = 0).first().onRight { pages ->
                _uiState.update { it.copy(journalPages = pages) }
            }
        }
    }

    private fun addToRecent(page: Page) {
        scope.launch {
            recentMutex.withLock {
                recentPageUuids.remove(page.uuid.value)
                recentPageUuids.add(0, page.uuid.value)
                if (recentPageUuids.size > 20) {
                    recentPageUuids.removeAt(recentPageUuids.lastIndex)
                }
                platformSettings.putString(recentPagesKey, recentPageUuids.joinToString(","))
                recentPagesByUuid[page.uuid.value] = page
                trimRecentPagesCache()
                val recent = recentPageUuids.mapNotNull { recentPagesByUuid[it] }.take(10)
                _uiState.update { it.copy(recentPages = recent) }
            }
        }
    }

    private fun hasGraphContent(path: String): Boolean =
        fileSystem.directoryExists("$path/pages") || fileSystem.directoryExists("$path/journals")

    /** Wipes the page/block cache, logging row counts and timings so a slow or interrupted wipe shows in the persisted logs. */
    @OptIn(DirectRepositoryWrite::class)
    private suspend fun clearPersistedCache(reason: String) {
        val pages = pageRepository.countPages().first().getOrNull() ?: 0L
        val blocks = blockRepository.countAllBlocks().getOrNull() ?: 0L
        logger.info("Clearing persistent cache ($reason): pages=$pages blocks=$blocks")
        _uiState.update { it.copy(statusMessage = "Clearing cached data ($pages pages, $blocks blocks)...") }
        // A single DELETE has no progress, and a wedged one logs nothing at all; say it is still running.
        val watchdog = scope.launch {
            var waitedMs = 0L
            while (true) {
                delay(wipeWatchdogIntervalMs)
                waitedMs += wipeWatchdogIntervalMs
                logger.warn("Still clearing persistent cache ($reason) after ${waitedMs / 1000}s")
                _uiState.update { it.copy(statusMessage = "Still clearing cached data (${waitedMs / 1000}s)...") }
            }
        }
        try {
            val blocksTime = measureTime { blockRepository.clear() }
            val pagesTime = measureTime { pageRepository.clear() }
            logger.info("Cleared persistent cache ($reason): pages in ${pagesTime.inWholeMilliseconds}ms, blocks in ${blocksTime.inWholeMilliseconds}ms")
        } finally {
            watchdog.cancel()
        }
    }

    /** How often a still-running cache wipe is reported; a var only so tests need not wait 10 s. */
    internal var wipeWatchdogIntervalMs: Long = WIPE_WATCHDOG_INTERVAL_MS

    @OptIn(DirectRepositoryWrite::class)
    fun triggerReindex() {
        val path = _uiState.value.currentGraphPath ?: return

        scope.launch {
            logger.info("Manually triggering re-index for $path")
            _uiState.update { it.copy(statusMessage = "Clearing database...") }
            
            clearPersistedCache("manual reindex")
            
            // Clear cached path to force GraphLoader to do a full scan
            platformSettings.putString(cachedGraphPathKey(), "")
            platformSettings.putString(CACHED_GRAPH_PATH_KEY, "") // legacy seed, else loadGraph falls back to it
            
            // Reload
            loadGraph(path)
        }
    }

    fun setGraphPath(path: String) {
        logger.info("setGraphPath: '$path'")
        _uiState.update { it.copy(currentGraphPath = path) }
        scope.launch {
            recentMutex.withLock {
                recentPageUuids = platformSettings.getString(recentPagesKey, "")
                    .split(",").filter { it.isNotEmpty() }.toMutableList()
                recentPagesByUuid.clear()
            }
            // refreshRecentPages() is deferred to onPhase1Complete inside loadGraph so that
            // getPageByUuid lookups run after the new graph's DB is populated, not while
            // loadGraph is mid-clear.
        }
        loadGraph(path)
    }

    fun loadGraph(notesPath: dev.stapler.stelekit.model.EffectiveNotesPath) = loadGraph(notesPath.value)

    /** Loads the current graph if the constructor deferred it ([StelekitViewModelDependencies.graphLoadDeferred]). */
    fun loadGraphOnceUnlocked() {
        if (loadStarted || !_uiState.value.onboardingCompleted) return
        _uiState.value.currentGraphPath?.let { loadGraph(it) }
    }

    @OptIn(DirectRepositoryWrite::class)
    fun loadGraph(path: String) {
        loadStarted = true
        // Set loading state synchronously so callers observe isFullyLoaded=false immediately,
        // eliminating the race where StateFlow.first{isFullyLoaded} catches the initial default.
        // fatalError is cleared so a stale error overlay never persists over a new successful load.
        _uiState.update { it.copy(isLoading = true, isFullyLoaded = false, statusMessage = "Loading graph from $path...", fatalError = null) }
        _indexingProgress.value = IndexingState.Idle
        val job = scope.launch {
            try {
                var graphExists = fileSystem.directoryExists(path)

                if (!graphExists) {
                    _uiState.update { it.copy(statusMessage = "Creating directory $path...") }
                    logger.info("Creating graph directory: $path")
                    val created = fileSystem.createDirectory(path)
                    if (created) graphExists = true
                }

                if (graphExists) {
                    _uiState.update { it.copy(statusMessage = "Checking database...") }
                    
                    // null = the count query failed (e.g. OutOfMemoryError); that must never read as "empty",
                    // or a populated cache is wiped and re-imported into the same exhausted heap.
                    val pageCount: Long? = pageRepository.countPages().first().getOrNull()

                    logger.info("Loading graph progressively from: $path (Page count: ${pageCount ?: "unknown"})")

                    // Per-graph marker: a switch must not look like "same graph" (stale cache) or wipe the
                    // other graph's incremental cache. The legacy global key seeds a graph's first load.
                    val cacheKey = cachedGraphPathKey()
                    var cachedPath = platformSettings.getString(cacheKey, "")
                        .ifEmpty { platformSettings.getString(CACHED_GRAPH_PATH_KEY, "") }

                    if (pageCount == 0L) {
                        logger.info("Database is empty - forcing full re-index")
                        cachedPath = ""
                    }

                    if (path != cachedPath && (pageCount ?: 0L) > 0L && !hasGraphContent(path)) {
                        // A folder with neither pages/ nor journals/ (e.g. a repo root whose notes live in a
                        // wiki subdirectory) would wipe a populated cache and then load nothing.
                        logger.warn("Not loading '$path': no pages/ or journals/ folder, but the database holds $pageCount pages (cached path '$cachedPath') - keeping the cache")
                        _uiState.update { it.copy(isLoading = false, statusMessage = "No pages or journals folder at $path") }
                        return@launch
                    }

                    if (pageCount == null) {
                        logger.warn("Page count unavailable - keeping the persistent cache for incremental load")
                    } else if (path != cachedPath) {
                        logger.info("Switching graph from '$cachedPath' to '$path' - Clearing persistent cache")
                        clearPersistedCache("graph switch")
                        platformSettings.putString(cacheKey, path)
                    } else {
                        logger.info("Loading same graph '$path' - Keeping persistent cache for incremental load")
                    }

                    withContext(Dispatchers.Default) {
                        graphLoader.loadGraphProgressive(
                            notesPath = dev.stapler.stelekit.model.EffectiveNotesPath(path),
                            immediateJournalCount = 10,
                            onProgress = { status ->
                                _uiState.update { it.copy(statusMessage = status) }
                            },
                            onPhase1Complete = {
                                logger.info("Phase 1 complete - UI is now interactive")
                                _uiState.update { it.copy(isLoading = false, statusMessage = "Ready") }

                                // Resolve saved recents now that Phase 1 has populated the DB.
                                // Running before loadGraph is finished would race with clear().
                                scope.launch { refreshRecentPages() }

                                // Ensure today's journal exists so it appears at the top of the
                                // journals list. No navigation — the list updates reactively.
                                scope.launch { journalService.ensureTodayJournal() }

                                // Load the section manifest from disk.
                                scope.launch { sectionManagementCoordinator.loadSectionManifest(dev.stapler.stelekit.model.EffectiveNotesPath(path)) }

                                startMidnightBoundaryWatcher()
                            },
                            onFullyLoaded = {
                                logger.info("Graph fully loaded")
                                _uiState.update { it.copy(isFullyLoaded = true, statusMessage = "Graph loaded completely.") }

                                // On warm start, onPhase1Complete's eager ensureTodayJournal() can
                                // race loadJournalsImmediate's disk scan and create a filePath=null
                                // duplicate for today before the externally-synced file is parsed.
                                // ensureTodayJournal() already merges duplicates for the same date;
                                // re-running it now (disk scan guaranteed done) heals that duplicate
                                // within this session instead of waiting for next launch/midnight.
                                scope.launch { journalService.ensureTodayJournal() }

                                // Start background full-indexing only after loadDirectory(METADATA_ONLY)
                                // has finished. Launching this earlier races with the batch loader:
                                // both paths generate identical deterministic UUIDs and interleaved
                                // delete+insert sequences cause UNIQUE constraint violations.
                                scope.launch(CoroutineName("lazy-phase3")) {
                                    delay(500) // let UI settle after Phase 1
                                    _indexingProgress.value = IndexingState.InProgress("Indexing pages...")
                                    try {
                                        graphLoader.indexRemainingPages { progress ->
                                            _indexingProgress.value = IndexingState.InProgress(progress)
                                        }
                                        _indexingProgress.value = IndexingState.Complete
                                        runUrlLinkRepairOnce(path)
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        _indexingProgress.value = IndexingState.Idle
                                        throw e
                                    } catch (e: Throwable) {
                                        // Catch Throwable (not just Exception) so OutOfMemoryError
                                        // during 8000+ page indexing doesn't crash via the default
                                        // uncaught exception handler.
                                        logger.error("Background indexing failed: ${e::class.simpleName}: ${e.message}")
                                        _indexingProgress.value = IndexingState.Idle
                                    }
                                }
                            }
                        )
                    }

                    logger.info("Graph loaded successfully")
                } else {
                    logger.error("Failed to load graph at $path — clearing stale path, graph_registry, and resetting onboarding")
                    platformSettings.clearLastNotesPath()
                    platformSettings.putBoolean("onboardingCompleted", false)
                    // Also clear the graph_registry so GraphManager doesn't restore
                    // a GraphInfo that points to this invalid path on the next launch.
                    platformSettings.putString("graph_registry", "")
                    _uiState.update {
                        it.copy(
                            currentGraphPath = null,
                            onboardingCompleted = false,
                            isLoading = false,
                            isFullyLoaded = true,
                            statusMessage = ""
                        )
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Normal structured-concurrency cancellation (e.g. scope shut down when
                // GraphContent leaves composition). Reset loading state so the UI doesn't
                // spin forever if this ViewModel is somehow still observed, then rethrow
                // so the coroutine machinery can clean up correctly.
                logger.info("loadGraph cancelled for path '$path' — scope is shutting down")
                _uiState.update { it.copy(isLoading = false) }
                throw e
            } catch (e: Exception) {
                val errorText = buildString {
                    append(e::class.simpleName ?: e::class.qualifiedName ?: "UnknownError")
                    e.message?.let { append(": ", sanitizeErrorMessage(it)) }
                }
                e.printStackTrace()
                logger.error("Error loading graph: $errorText")
                _uiState.update { it.copy(isLoading = false, isFullyLoaded = true, statusMessage = "Error: $errorText", fatalError = errorText) }
            } catch (e: Throwable) {
                // OutOfMemoryError, NoClassDefFoundError, and other JVM errors must not crash
                // the app silently. Surface as a recoverable error state so the user sees
                // a message instead of a black screen. fatalError is shown on the error
                // report screen where the user can copy the full message for filing a bug.
                val errorText = buildString {
                    append(e::class.simpleName ?: e::class.qualifiedName ?: "UnknownError")
                    e.message?.let { append(": ", sanitizeErrorMessage(it)) }
                }
                logger.error("Fatal error loading graph (Throwable): $errorText")
                _uiState.update { it.copy(isLoading = false, isFullyLoaded = true, statusMessage = "Error: $errorText", fatalError = errorText) }
            }
        }
        // Guarantee isLoading resets if the job is cancelled before reaching its first
        // suspension point (i.e. scope.cancel() called before the coroutine starts running).
        job.invokeOnCompletion { cause ->
            if (cause is kotlinx.coroutines.CancellationException) {
                _uiState.update { it.copy(isLoading = false) }
            }
        }
    }

    fun refreshCurrentPage() {
        val currentScreen = _uiState.value.currentScreen
        if (currentScreen is Screen.PageView) {
            scope.launch {
                pageRepository.getPageByUuid(currentScreen.page.uuid).first().getOrNull()?.let { updatedPage ->
                    _uiState.update { it.copy(currentScreen = Screen.PageView(updatedPage)) }
                }
            }
        }
    }

    fun reloadCurrentPageFromDisk() {
        val currentScreen = _uiState.value.currentScreen
        if (currentScreen is Screen.PageView) {
            scope.launch {
                _uiState.update { it.copy(isContentFetching = true) }
                try {
                    graphLoader.loadFullPage(currentScreen.page.uuid.value, force = true)
                    refreshCurrentPage()
                } finally {
                    _uiState.update { it.copy(isContentFetching = false) }
                }
            }
        }
    }

    @OptIn(DirectRepositoryWrite::class)
    fun toggleFavorite(page: Page) {
        scope.launch {
            pageRepository.toggleFavorite(page.uuid)
            _uiState.update { it.copy(statusMessage = "Toggled favorite: ${page.name}") }
            refreshCurrentPage()
        }
    }

    @OptIn(DirectRepositoryWrite::class)
    fun toggleFavorite(pageUuid: String) {
        scope.launch {
            pageRepository.toggleFavorite(PageUuid(pageUuid))
            refreshCurrentPage()
        }
    }

    @OptIn(DirectRepositoryWrite::class)
    fun clear() {
        scope.launch {
            blockRepository.clear()
            pageRepository.clear()
        }
    }

    @OptIn(DirectRepositoryWrite::class)
    fun indentBlock(blockUuid: String) {
        scope.launch {
            blockRepository.indentBlock(BlockUuid(blockUuid))
        }
    }

    @OptIn(DirectRepositoryWrite::class)
    fun outdentBlock(blockUuid: String) {
        scope.launch {
            blockRepository.outdentBlock(BlockUuid(blockUuid))
        }
    }

    @OptIn(DirectRepositoryWrite::class)
    fun moveBlockUp(blockUuid: String) {
        scope.launch {
            blockRepository.moveBlockUp(BlockUuid(blockUuid))
        }
    }

    @OptIn(DirectRepositoryWrite::class)
    fun moveBlockDown(blockUuid: String) {
        scope.launch {
            blockRepository.moveBlockDown(BlockUuid(blockUuid))
        }
    }

    @OptIn(DirectRepositoryWrite::class)
    fun moveBlock(blockUuid: String, newParentUuid: String?, newPosition: String) {
        scope.launch {
            blockRepository.moveBlock(BlockUuid(blockUuid), newParentUuid?.let { BlockUuid(it) }, newPosition)
        }
    }

    fun requestEditBlock(blockUuid: BlockUuid?, cursorIndex: Int? = null) {
        _uiState.update { it.copy(editingBlockId = blockUuid, editingCursorIndex = cursorIndex) }
    }

    @OptIn(DirectRepositoryWrite::class)
    fun addNewBlock(currentBlockUuid: String) {
        scope.launch {
            val currentBlockResult = blockRepository.getBlockByUuid(BlockUuid(currentBlockUuid)).first()
            val currentBlock = currentBlockResult.getOrNull() ?: return@launch

            val siblingsResult = blockRepository.getBlockSiblings(BlockUuid(currentBlockUuid)).first()
            val siblings = siblingsResult.getOrNull() ?: emptyList()

            val newPosition = currentBlock.position + 1
            
            // Shift siblings
            val siblingsToShift = siblings.filter { it.position >= newPosition }
            val updatedSiblings = siblingsToShift.map { it.copy(position = it.position + 1) }

            val now = kotlin.time.Clock.System.now()
            val newBlock = Block(
                uuid = BlockUuid(generateUuid()),
                pageUuid = currentBlock.pageUuid,
                parentUuid = currentBlock.parentUuid,
                leftUuid = currentBlock.uuid,
                content = "",
                level = currentBlock.level,
                position = newPosition,
                createdAt = now,
                updatedAt = now,
                properties = emptyMap(),
                isLoaded = true
            )

            val blocksToSave = updatedSiblings + newBlock
            blockRepository.saveBlocks(blocksToSave)

            requestEditBlock(newBlock.uuid)
        }
    }

    /**
     * Add a new block to the end of a page
     */
    @OptIn(DirectRepositoryWrite::class)
    fun addBlockToPage(pageUuid: String) {
        scope.launch {
            val pageResult = pageRepository.getPageByUuid(PageUuid(pageUuid)).first()
            val page = pageResult.getOrNull() ?: return@launch

            val blocksResult = blockRepository.getBlocksForPage(page.uuid).first()
            val blocks = blocksResult.getOrNull() ?: emptyList()
            
            // Filter only top-level blocks (no parent)
            val topLevelBlocks = blocks.filter { it.parentUuid == null }.sortedBy { it.position }
            val lastBlock = topLevelBlocks.lastOrNull()
            
            val newPosition = dev.stapler.stelekit.util.FractionalIndexing.generateKeyBetween(lastBlock?.position, null)
            val now = kotlin.time.Clock.System.now()
            
            val newBlock = Block(
                uuid = BlockUuid(generateUuid()),
                pageUuid = page.uuid,
                parentUuid = null,
                leftUuid = lastBlock?.uuid,
                content = "",
                level = 0,
                position = newPosition,
                createdAt = now,
                updatedAt = now,
                properties = emptyMap(),
                isLoaded = true
            )

            blockRepository.saveBlock(newBlock)
            requestEditBlock(newBlock.uuid)
        }
    }

    @OptIn(DirectRepositoryWrite::class)
    fun splitBlock(blockUuid: String, cursorPosition: Int) {
        scope.launch {
            blockRepository.splitBlock(BlockUuid(blockUuid), cursorPosition).onRight { newBlock ->
                requestEditBlock(newBlock.uuid)
            }
        }
    }

    @OptIn(DirectRepositoryWrite::class)
    fun mergeBlock(blockUuid: String) {
        scope.launch {
            val currentBlockResult = blockRepository.getBlockByUuid(BlockUuid(blockUuid)).first()
            val currentBlock = currentBlockResult.getOrNull() ?: return@launch

            // Get ALL siblings including current block
            val pageBlocksResult = blockRepository.getBlocksForPage(currentBlock.pageUuid).first()
            val allBlocks = pageBlocksResult.getOrNull() ?: return@launch
            val siblings = allBlocks
                .filter { it.parentUuid == currentBlock.parentUuid }
                .sortedBy { it.position }

            val currentIndex = siblings.indexOfFirst { it.uuid == currentBlock.uuid }

            if (currentIndex > 0) {
                val prevBlock = siblings[currentIndex - 1]
                blockRepository.mergeBlocks(prevBlock.uuid, BlockUuid(blockUuid), "").onRight {
                    requestEditBlock(prevBlock.uuid, prevBlock.content.length)
                }
            }
        }
    }

    @OptIn(DirectRepositoryWrite::class)
    fun handleBackspace(blockUuid: String) {
        scope.launch {
            val blockUuidTyped = BlockUuid(blockUuid)
            val currentBlockResult = blockRepository.getBlockByUuid(blockUuidTyped).first()
            val currentBlock = currentBlockResult.getOrNull() ?: return@launch

            val pageBlocksResult = blockRepository.getBlocksForPage(currentBlock.pageUuid).first()
            val allBlocks = pageBlocksResult.getOrNull() ?: return@launch
            val siblings = allBlocks
                .filter { it.parentUuid == currentBlock.parentUuid }
                .sortedBy { it.position }

            val currentIndex = siblings.indexOfFirst { it.uuid == currentBlock.uuid }

            if (currentIndex > 0) {
                val previousBlock = siblings[currentIndex - 1]
                blockRepository.deleteBlock(blockUuidTyped)
                requestEditBlock(previousBlock.uuid, previousBlock.content.length)
            } else if (currentBlock.parentUuid != null) {
                val parent = allBlocks.find { it.uuid == currentBlock.parentUuid }
                blockRepository.deleteBlock(blockUuidTyped)
                if (parent != null) {
                    requestEditBlock(parent.uuid, parent.content.length)
                }
            } else if (siblings.size > 1) {
                val nextBlock = siblings[1]
                blockRepository.deleteBlock(blockUuidTyped)
                requestEditBlock(nextBlock.uuid, 0)
            }
        }
    }

    fun focusPreviousBlock(blockUuid: String) {
        scope.launch {
            val currentBlockResult = blockRepository.getBlockByUuid(BlockUuid(blockUuid)).first()
            val currentBlock = currentBlockResult.getOrNull() ?: return@launch

            val pageBlocksResult = blockRepository.getBlocksForPage(currentBlock.pageUuid).first()
            val allBlocks = pageBlocksResult.getOrNull() ?: return@launch
            val sortedBlocks = dev.stapler.stelekit.outliner.BlockSorter.sort(allBlocks)

            val currentIndex = sortedBlocks.indexOfFirst { it.uuid.value == blockUuid }

            if (currentIndex > 0) {
                val prevBlock = sortedBlocks[currentIndex - 1]
                requestEditBlock(prevBlock.uuid, prevBlock.content.length)
            }
        }
    }

    fun focusNextBlock(blockUuid: String) {
        scope.launch {
            val currentBlockResult = blockRepository.getBlockByUuid(BlockUuid(blockUuid)).first()
            val currentBlock = currentBlockResult.getOrNull() ?: return@launch

            val pageBlocksResult = blockRepository.getBlocksForPage(currentBlock.pageUuid).first()
            val allBlocks = pageBlocksResult.getOrNull() ?: return@launch
            val sortedBlocks = dev.stapler.stelekit.outliner.BlockSorter.sort(allBlocks)

            val currentIndex = sortedBlocks.indexOfFirst { it.uuid.value == blockUuid }

            if (currentIndex != -1 && currentIndex < sortedBlocks.size - 1) {
                val nextBlock = sortedBlocks[currentIndex + 1]
                requestEditBlock(nextBlock.uuid, 0)
            }
        }
    }

    private val homeSketchFlag = dev.stapler.stelekit.projectbridge.HomeSketchFlag(
        dev.stapler.stelekit.projectbridge.ProjectBridgeSettings(platformSettings),
    )

    /** The `homeSketch` flag as state, so nav entries and the route recompose when it flips. */
    val homeSketchEnabledState: StateFlow<Boolean> get() = homeSketchFlag.enabled

    /** The `homeSketch` flag, read live from storage; off by default. */
    val homeSketchEnabled: Boolean get() = homeSketchFlag.readLive()

    /** Persists the flag; turning it off while on the Sketch screen leaves for Journals. */
    fun setHomeSketchEnabled(on: Boolean) {
        homeSketchFlag.set(on)
        if (!on && _uiState.value.currentScreen is Screen.Sketch) navigateTo(Screen.Journals)
    }

    @OptIn(DirectRepositoryWrite::class)
    fun navigateTo(requested: Screen, addToHistory: Boolean = true) {
        // Old Gallery/AssetBrowser values (saved state, deep links, palette ids) never reach the back stack.
        val screen = LegacyScreenAlias.resolve(requested)
        if (screen is Screen.Sketch && !homeSketchEnabled) return
        val navStart = kotlin.time.Clock.System.now().toEpochMilliseconds()
        // addToRecent must run outside the update lambda — it has side effects (launches a
        // coroutine, calls platformSettings) and calls _uiState.update itself, which would
        // create a nested update.
        if (screen is Screen.PageView) addToRecent(screen.page)
        _uiState.update { state ->
            val newHistory = if (addToHistory) {
                // Trim any forward history and add new screen
                val trimmed = state.navigationHistory.take(state.historyIndex + 1)
                trimmed + screen
            } else {
                state.navigationHistory
            }
            val newIndex = if (addToHistory) newHistory.size - 1 else state.historyIndex

            state.copy(
                currentScreen = screen,
                currentPage = if (screen is Screen.PageView) screen.page else null,
                navigationHistory = newHistory,
                historyIndex = newIndex,
                statusMessage = when(screen) {
                    is Screen.PageView -> "Opened page: ${screen.page.name}"
                    is Screen.Journals -> "Opened Journals"
                    is Screen.Flashcards -> "Opened Flashcards"
                    is Screen.AllPages -> "Opened All Pages"
                    is Screen.Notifications -> "Opened Notifications"
                    is Screen.Logs -> "Opened Logs"
                    is Screen.BackgroundJobs -> "Opened Background jobs"
                    is Screen.Performance -> "Opened Performance"
                    is Screen.Console -> "Opened Console"
                    is Screen.GlobalUnlinkedReferences -> "Opened Unlinked References"
                    is Screen.Import -> "Import text as new page"
                    is Screen.LibraryStats -> "Opened ${I18n.get(I18n.NAV_GRAPH_STATS)}"
                    is Screen.VaultUnlock -> "Vault locked"
                    is Screen.Library -> "Opened ${I18n.get(I18n.NAV_LIBRARY)}"
                    is Screen.Gallery, is Screen.AssetBrowser -> "Opened ${I18n.get(I18n.NAV_LIBRARY)}"
                    is Screen.Sketch -> "Opened Sketch"
                    is Screen.DriveBrowser -> "Opened Google Drive"
                    is Screen.AssetDetail -> "Opened Asset: ${screen.assetUuid.value}"
                    is Screen.AnnotationEditor -> "Opened Annotation Editor"
                }
            )
        }
        val navEnd = kotlin.time.Clock.System.now().toEpochMilliseconds()
        val navDurationMs = navEnd - navStart
        histogramWriter?.record("navigation", navDurationMs)
        spanEmitter.emit(
            name = "navigation",
            startMs = navStart,
            endMs = navEnd,
            attrs = mapOf(
                "screen" to screen::class.simpleName.orEmpty(),
                "duration.ms" to navDurationMs.toString(),
            )
        )
        if (screen is Screen.PageView) {
            refreshCurrentPage()
            // Skip loadFullPage when a pending conflict exists — the DB has the user's edits
            // and loading from disk would overwrite them before the conflict dialog appears.
            if (!checkAndShowPendingConflict(screen)) {
                scope.launch {
                    _uiState.update { it.copy(isContentFetching = true) }
                    try {
                        // Re-read from disk on every navigation so stale in-memory copies are evicted.
                        // Uses the mtime guard internally so this is cheap when nothing changed.
                        graphLoader.loadFullPage(screen.page.uuid.value)
                    } finally {
                        _uiState.update { it.copy(isContentFetching = false) }
                    }
                }
            }
            // Fire-and-forget visit tracking — does not block navigation
            scope.launch {
                searchRepository.recordPageVisit(screen.page.uuid)
            }
        }
        updateCommands()
    }

    /**
     * Navigate back in history (Alt+Left or Cmd+[)
     */
    fun goBack(): Boolean {
        val state = _uiState.value
        if (!state.canGoBack) return false

        val newIndex = state.historyIndex - 1
        val screen = state.navigationHistory[newIndex]
        _uiState.update {
            it.copy(
                currentScreen = screen,
                currentPage = if (screen is Screen.PageView) screen.page else null,
                historyIndex = newIndex,
                statusMessage = "Back"
            )
        }
        updateCommands()
        checkAndShowPendingConflict(screen)
        return true
    }

    /**
     * Navigate forward in history (Alt+Right or Cmd+])
     */
    fun goForward(): Boolean {
        val state = _uiState.value
        if (!state.canGoForward) return false

        val newIndex = state.historyIndex + 1
        val screen = state.navigationHistory[newIndex]
        _uiState.update {
            it.copy(
                currentScreen = screen,
                currentPage = if (screen is Screen.PageView) screen.page else null,
                historyIndex = newIndex,
                statusMessage = "Forward"
            )
        }
        updateCommands()
        checkAndShowPendingConflict(screen)
        return true
    }

    fun navigateTo(destination: String) {
        val newScreen = when (destination) {
            "journals" -> Screen.Journals
            "flashcards" -> Screen.Flashcards
            "all-pages" -> Screen.AllPages()
            "notifications" -> Screen.Notifications
            "logs" -> Screen.Logs()
            "background-jobs" -> Screen.BackgroundJobs
            else -> Screen.Journals
        }
        navigateTo(newScreen)
    }

    /**
     * Navigate to a page by its name (used for wiki links)
     * Creates the page if it doesn't exist
     */
    fun navigateToPageByName(pageName: String) {
        scope.launch {
            // Try to find the page in the DB first
            val existingPage = pageRepository.getPageByName(pageName).first().getOrNull()
            if (existingPage != null) {
                navigateTo(Screen.PageView(existingPage))
                return@launch
            }

            // Page not in DB — check if it exists on disk and priority-load it
            val loadedPage = graphLoader.loadPageByName(PageName(pageName))
            if (loadedPage != null) {
                navigateTo(Screen.PageView(loadedPage))
                return@launch
            }

            // File doesn't exist on disk either — create a new empty page
            val newPage = createPage(pageName)
            if (newPage != null) {
                navigateTo(Screen.PageView(newPage))
            } else {
                _uiState.update { it.copy(statusMessage = "Failed to create page: $pageName") }
            }
        }
    }
    
    fun navigateToPageByUuid(pageUuid: String) {
        scope.launch {
            val page = pageRepository.getPageByUuid(PageUuid(pageUuid)).first().getOrNull()
            if (page != null) {
                navigateTo(Screen.PageView(page))
            } else {
                _uiState.update { it.copy(statusMessage = "Page not found: $pageUuid") }
            }
        }
    }
    
    /**
     * Navigate to the annotation editor for [imageAnnotationUuid].
     *
     * [pageUuid] is optional — if provided it is stored in the screen so the editor can
     * expose a "Go to page" action that returns here.
     */
    override fun navigateToAnnotationEditor(imageAnnotationUuid: String, pageUuid: String?) {
        navigateTo(Screen.AnnotationEditor(imageAnnotationUuid = ImageAnnotationUuid(imageAnnotationUuid), pageUuid = pageUuid))
    }

    /** Opens the Library filtered to annotated photos (formerly the Gallery). */
    fun navigateToGallery() {
        navigateTo(Screen.Library(initialFilter = LibraryFilter.Annotated))
    }

    fun navigateToBlock(blockUuid: String) {
        scope.launch {
            val block = blockRepository.getBlockByUuid(BlockUuid(blockUuid)).first().getOrNull()
            if (block != null) {
                val page = pageRepository.getPageByUuid(block.pageUuid).first().getOrNull()
                if (page != null) {
                    navigateTo(Screen.PageView(page))
                    // TODO: Scroll to block
                }
            }
        }
    }

    /**
     * Bulk delete pages by UUID. Deletes from database and removes disk files.
     * Refreshes the regular pages list after deletion.
     */
    @OptIn(DirectRepositoryWrite::class)
    fun bulkDeletePages(uuids: List<String>) {
        scope.launch {
            uuids.forEach { uuid ->
                try {
                    // Look up page to get file path before deleting
                    val page = pageRepository.getPageByUuid(PageUuid(uuid)).first().getOrNull()
                    pageRepository.deletePage(PageUuid(uuid))
                    // Remove from disk if file path is known
                    page?.filePath?.takeIf { it.isNotBlank() }?.let { path ->
                        fileSystem.deleteFile(path)
                        // A deleted page can never be resolved by re-navigating to it — drop any
                        // stale conflict entry now so the sidebar/All Pages count doesn't outlive
                        // the page it refers to.
                        clearPendingConflict(path)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.error("Failed to delete page $uuid", e)
                }
            }
            loadMoreRegularPages(reset = true)
        }
    }

    /**
     * Create a new page with the given name. If a non-empty [defaultSection] is set in AppState
     * and the page is not a journal, the page is assigned to that section (Story 5.8).
     */
    @OptIn(DirectRepositoryWrite::class)
    private suspend fun createPage(pageName: String): Page? {
        return try {
            val now = kotlin.time.Clock.System.now()
            val uuid = generateUuid()

            // Detect if this is a journal page (matches date patterns like 2026-01-21 or 2026_01_21)
            val isJournal = pageName.matches(Regex("^\\d{4}[-_]\\d{2}[-_]\\d{2}$"))

            // Story 5.8: assign new non-journal pages to the default section when set
            val sectionId = if (!isJournal) _uiState.value.defaultSection else SectionId.Global

            val newPage = Page(
                uuid = PageUuid(uuid),
                name = pageName,
                namespace = null,
                filePath = null, // Will be set when saving
                createdAt = now,
                updatedAt = now,
                properties = emptyMap(),
                isFavorite = false,
                isJournal = isJournal,
                sectionId = sectionId,
            )

            if (writeActor != null) {
                writeActor.savePage(newPage)
            } else {
                pageRepository.savePage(newPage)
            }
            logger.info("Created new page: $pageName")
            newPage
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.error("Failed to create page: $pageName", e)
            null
        }
    }

    /**
     * Generate a UUID for new entities
     */
    private fun generateUuid(): String {
        return dev.stapler.stelekit.util.UuidGenerator.generateV7()
    }

    /**
     * Get the content of a block by its UUID
     */
    override suspend fun getBlockContent(blockUuid: String): String? {
        val blockResult = blockRepository.getBlockByUuid(BlockUuid(blockUuid)).first()
        return blockResult.getOrNull()?.content
    }

    /**
     * Start the auto-save processor and subscribe to external file-change events
     * from GraphLoader to detect editing conflicts.
     */
    fun startAutoSave() {
        graphWriter.startAutoSave()
        observeExternalFileChanges()
        logger.info("Auto-save started")
    }

    /**
     * Called by the host Activity when the OS signals memory pressure
     * (TRIM_MEMORY_RUNNING_CRITICAL). Cancels any in-flight background indexing so the
     * coroutine and its parse buffers can be reclaimed immediately.
     */
    fun onMemoryPressure(level: MemoryPressureLevel = MemoryPressureLevel.Moderate) {
        graphLoader.cancelBackgroundWork()
        memoryPressureListeners.notifyListeners(level)
    }

    /** Other stacks (asset pipeline) subscribe here to shed background work under memory pressure. */
    val memoryPressureListeners = MemoryPressureListeners()

    fun close() {
        scope.cancel()
    }

    /**
     * Collects [GraphLoader.externalFileChanges] and intercepts changes to pages
     * the user is currently editing, surfacing a conflict dialog instead of
     * silently reloading.
     *
     * Using a SharedFlow keeps GraphLoader free of any UI/ViewModel dependency
     * (ISP: GraphLoader only knows about file events, not editing state).
     */
    private fun observeExternalFileChanges() {
        scope.launch {
            graphLoader.externalFileChanges.collect { event ->
                val state = _uiState.value
                val editingBlockUuid = state.editingBlockId
                // A page is "currently viewed" either via Screen.PageView, or by being one of
                // the pages BlockStateManager is actively observing (e.g. journal entries visible
                // on the Journals screen — that screen has no single Screen.PageView to match).
                var currentPage = (state.currentScreen as? Screen.PageView)?.page
                if (currentPage == null) {
                    for (uuid in blockStateManager?.activePageUuids?.value ?: emptySet()) {
                        val candidate = pageRepository.getPageByUuid(PageUuid(uuid)).first().getOrNull()
                        if (candidate?.filePath == event.filePath) {
                            currentPage = candidate
                            break
                        }
                    }
                }
                if (currentPage == null || currentPage.filePath != event.filePath) {
                    // User is not currently viewing this page, so there is no in-progress edit
                    // session for it (BlockStateManager only tracks blocks for viewed pages).
                    // Apply the disk content directly so it is never lost on reload — but first
                    // snapshot the first block's current content into pendingConflicts, so that
                    // if the user later navigates here, checkAndShowPendingConflict() can still
                    // offer a review/undo dialog for what the auto-apply overwrote.
                    event.suppress()
                    val pageName = FileUtils.decodeFileName(
                        event.filePath.substringAfterLast('/').removeSuffix(".md.stek").removeSuffix(".md")
                    )
                    val existing = state.pendingConflicts[event.filePath]
                    val previousContent: String
                    val pageExistedLocally: Boolean
                    if (existing != null) {
                        previousContent = existing.previousContent
                        pageExistedLocally = existing.pageExistedLocally
                    } else {
                        val existingPage = pageRepository.getPageByName(pageName).first().getOrNull()
                        val localBlocks = existingPage?.let { p ->
                            blockRepository.getBlocksForPage(p.uuid).first().getOrNull()
                        }
                        previousContent = localBlocks?.minByOrNull { it.position }?.content ?: ""
                        // A blank first block does not mean "no local edit" — content can live in
                        // later blocks (e.g. a blank root bullet with real children). Only treat
                        // this as safe to auto-resolve when the page genuinely has no local content
                        // anywhere, not just an empty first block.
                        pageExistedLocally = existingPage != null && localBlocks.orEmpty().any { it.content.isNotBlank() }
                    }
                    if (existing == null || existing.diskContent != event.content) {
                        _uiState.update { it.copy(
                            pendingConflicts = it.pendingConflicts + (event.filePath to PendingConflict(
                                filePath = event.filePath,
                                pageName = pageName,
                                diskContent = event.content,
                                previousContent = previousContent,
                                pageExistedLocally = pageExistedLocally,
                            ))
                        )}
                        if (existing == null) {
                            sendSnackbar("\"$pageName\" was updated from disk — open it to review")
                        }
                    }
                    // Fire-and-forget: the pendingConflicts entry above is the durable record of
                    // this change, so callers observing UI state don't need to wait on the DB
                    // write landing. Not awaited here so a slow/queued write can't stall the
                    // shared collector coroutine and delay processing of the next file event.
                    //
                    // Caught locally so one malformed file degrades to a logged skip instead of
                    // a full-screen fatalError for the whole app (unlike scope's own handler).
                    scope.launch {
                        try {
                            graphLoader.applyExternalFileChange(FilePath(event.filePath), event.content)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            logger.error("applyExternalFileChange failed for '${event.filePath}': ${e.message}", e)
                        }
                    }
                    return@collect
                }

                // Evict only this page's hierarchy cache so unrelated pages stay warm.
                blockStateManager?.cacheEvictPage(currentPage.uuid)

                // Four-tier protection:
                // 1. Actively editing a block right now.
                // 2. Page has dirty blocks (locally-modified, DB save confirmed but not yet
                //    written to disk within the ~300ms debounce window).
                // 3. A debounced disk write is pending — dirty flag was already cleared by DB
                //    confirmation, but the file hasn't landed on disk yet. Without this tier
                //    an external change arriving in that 300ms window bypasses the dialog and
                //    silently overwrites local content.
                // 4. A structural op (split/merge/delete) is in the actor queue but has not
                //    yet committed to the DB. Without this tier an external change arriving
                //    in the actor-queue window silently races with the structural op.
                val dirtyUuids = blockStateManager?.dirtyBlockUuids ?: emptySet()
                val pageHasDirtyBlocks = blockStateManager
                    ?.blocks?.value?.get(currentPage.uuid.value)
                    ?.any { it.uuid.value in dirtyUuids }
                    ?: false
                val hasPendingDiskWrite = blockStateManager?.hasPendingDiskWrite(currentPage.uuid.value) ?: false
                val hasActorPending = blockStateManager?.hasActorPendingWrites ?: false
                val shouldProtect = editingBlockUuid != null || pageHasDirtyBlocks || hasPendingDiskWrite || hasActorPending
                if (!shouldProtect) return@collect

                // Cancel the pending disk write so auto-save cannot overwrite the disk file
                // while the conflict dialog is open. If the user picks "Keep Local", we
                // re-queue the write explicitly in keepLocalChanges().
                blockStateManager?.cancelPendingDiskSave(currentPage.uuid.value)

                // Suppress GraphLoader's automatic re-import — we handle it via the dialog
                event.suppress()

                // Use the actively-editing block for the conflict dialog; fall back to first
                // dirty block on the page if the user has clicked away.
                val conflictBlockUuid = editingBlockUuid?.value
                    ?: dirtyUuids.firstOrNull { uuid ->
                        blockStateManager?.blocks?.value?.get(currentPage.uuid.value)
                            ?.any { it.uuid.value == uuid } == true
                    }
                    ?: return@collect

                // Read the latest local blocks from BlockStateManager's optimistic state, falling
                // back to a full page fetch (not a single-block read) — DiskConflictBlockMatcher's
                // buildBlockPath needs the whole sibling set to compute the target's ordinal
                // position, not just the target block itself. Reused below for the block matcher's
                // localBlocks argument rather than issuing a second DB query — this function only
                // fires when the four-tier protection trips, exactly the scenarios where the DB can
                // lag behind BlockStateManager's current optimistic tree shape.
                val localBlocks = blockStateManager
                    ?.blocks?.value?.get(currentPage.uuid.value)
                    ?: blockRepository.getBlocksForPage(currentPage.uuid).first().getOrNull() ?: emptyList()

                val localContent = localBlocks.find { it.uuid.value == conflictBlockUuid }?.content ?: ""

                val diskBlockContent = tryMatchDiskBlockContent(localBlocks, conflictBlockUuid, event.content)

                // FileRegistry's change signal is a whole-file byte comparison, so it fires on
                // any disk write to the page — including one that simply persisted this exact
                // edit (e.g. our own debounced save landing, or a disk copy that already matches).
                // DiskConflict.ifReal() is the only way to construct one — it enforces the
                // hasRealConflict check at the type level, so this branch cannot skip it.
                val conflict = DiskConflict.ifReal(
                    pageUuid = currentPage.uuid.value,
                    pageName = currentPage.name,
                    filePath = event.filePath,
                    editingBlockUuid = BlockUuid(conflictBlockUuid),
                    localContent = localContent,
                    diskContent = event.content,
                    diskBlockContent = diskBlockContent
                )
                if (conflict == null) {
                    // Local already matches disk, but the watcher left the file unapplied (the event was
                    // suppressed above): without this the pre-write guard would silently drop the save.
                    graphLoader.acknowledgeDiskContent(event.filePath)
                    blockStateManager?.queuePageSave(currentPage.uuid.value)
                    return@collect
                }

                _uiState.update { it.copy(diskConflict = conflict) }
            }
        }
    }

    /**
     * If [screen] is a [Screen.PageView] with a stored [PendingConflict], builds a
     * [DiskConflict] from current DB blocks and shows the conflict dialog. Also skips the
     * normal [GraphLoader.loadFullPage] call so the DB is not overwritten with the disk
     * content before the user gets a chance to choose.
     *
     * Does **not** remove the [PendingConflict] entry from `pendingConflicts` — it is
     * intentionally retained until an explicit resolve action clears it (see
     * [clearPendingConflict]), so the sidebar's persistent conflict indicator stays accurate
     * for as long as the conflict is genuinely unresolved, including while this dialog is
     * open. Removing it here (as an earlier version of this code did) reintroduces the bug
     * this lifecycle fix exists to close.
     *
     * Returns true if a pending conflict was found (caller should skip loadFullPage).
     */
    private fun checkAndShowPendingConflict(screen: Screen): Boolean {
        if (screen !is Screen.PageView) return false
        val filePath = screen.page.filePath ?: return false
        val pending = _uiState.value.pendingConflicts[filePath] ?: return false
        scope.launch {
            val allBlocksForPage = blockRepository.getBlocksForPage(screen.page.uuid)
                .first().getOrNull() ?: emptyList()
            val firstBlock = allBlocksForPage.minByOrNull { it.position }
            val latestPending = _uiState.value.pendingConflicts[filePath] ?: pending

            // The page had no local content anywhere before this change (e.g. a host-directory
            // import of a brand-new page) — there is no local edit to protect. Note this is
            // !pageExistedLocally, not previousContent.isBlank(): a blank *first* block doesn't
            // mean the page had no local content, since real content can live in later blocks.
            if (!latestPending.pageExistedLocally) {
                clearPendingConflict(filePath)
                return@launch
            }

            // The disk content was already auto-applied to the DB at detection time (see
            // observeExternalFileChanges), so firstBlock now holds the disk content, not the
            // user's prior content — that prior content only survives in previousContent.
            // DiskConflict.ifReal() enforces going through DiskConflictBlockMatcher rather than
            // comparing previousContent against the raw whole-file diskContent — this call site
            // used to skip that matching entirely, flagging a conflict on any multi-block page
            // even when the block itself was unchanged on disk.
            val diskBlockContent = firstBlock?.let {
                tryMatchDiskBlockContent(allBlocksForPage, it.uuid.value, latestPending.diskContent)
            }
            val conflict = DiskConflict.ifReal(
                pageUuid = screen.page.uuid.value,
                pageName = screen.page.name,
                filePath = filePath,
                editingBlockUuid = firstBlock?.uuid,
                localContent = latestPending.previousContent,
                diskContent = latestPending.diskContent,
                diskBlockContent = diskBlockContent,
            )
            if (conflict == null) {
                clearPendingConflict(filePath)
                return@launch
            }

            _uiState.update { state -> state.copy(diskConflict = conflict) }
        }
        return true
    }

    fun clearFatalError() {
        _uiState.update { it.copy(fatalError = null) }
    }

    /**
     * Resolve disk conflict: keep the user's local content and write it back over the
     * disk version that was applied to the DB.
     *
     * For the off-page-then-navigate path, the DB and BlockStateManager already hold the
     * auto-applied disk content by the time this runs — [DiskConflict.localContent] is
     * sourced from a pre-overwrite snapshot ([PendingConflict.previousContent]), not from
     * live BlockStateManager state, so it must be written back explicitly rather than
     * assumed to already be sitting in BlockStateManager's dirty state.
     */
    @OptIn(DirectRepositoryWrite::class)
    fun keepLocalChanges() {
        val conflict = _uiState.value.diskConflict ?: return
        _uiState.update { it.copy(diskConflict = null) }
        scope.launch {
            // The user chose their version over the disk's: lift the pre-write guard before the save below.
            graphLoader.acknowledgeDiskContent(conflict.filePath)
            if (conflict.editingBlockUuid != null) {
                val block = blockRepository.getBlockByUuid(conflict.editingBlockUuid).first().getOrNull()
                if (block != null) {
                    val updatedBlock = block.copy(content = conflict.localContent, updatedAt = kotlin.time.Clock.System.now())
                    val saveResult = writeActor?.execute { blockRepository.saveBlock(updatedBlock) }
                        ?: blockRepository.saveBlock(updatedBlock)
                    saveResult.onLeft { error ->
                        logger.error("keepLocalChanges failed to save block for page ${conflict.pageUuid}: ${error.message}")
                    }
                }
            }
            blockStateManager?.savePageNow(conflict.pageUuid)
            clearPendingConflict(conflict.filePath)
        }
    }

    /**
     * Resolve disk conflict: discard in-progress edits and reload from the disk
     * version.
     */
    fun acceptDiskVersion() {
        val conflict = _uiState.value.diskConflict ?: return
        _uiState.update { it.copy(diskConflict = null) }
        scope.launch {
            graphLoader.parseAndSavePage(FilePath(conflict.filePath), conflict.diskContent, dev.stapler.stelekit.parsing.ParseMode.FULL)
            // Flush the accepted disk content back to disk immediately. Without this,
            // any auto-save that ran during the dialog would have written local content
            // to disk, leaving disk/DB out of sync after we update the DB here.
            blockStateManager?.savePageNow(conflict.pageUuid)
            clearPendingConflict(conflict.filePath)
        }
    }

    /**
     * Resolve disk conflict: inline both versions as git-style conflict markers
     * inside the editing block so the user can manually choose what to keep.
     *
     * The block content becomes:
     *   <<<<<<< Your edit
     *   <local content>
     *   =======
     *   <disk content — first changed line>
     *   >>>>>>> Disk
     *
     * The conflict dialog is dismissed and the block enters edit mode so the user
     * can resolve the markers immediately.
     */
    @OptIn(DirectRepositoryWrite::class)
    fun manualResolve() {
        val conflict = _uiState.value.diskConflict ?: return
        _uiState.update { it.copy(diskConflict = null) }
        scope.launch {
            graphLoader.acknowledgeDiskContent(conflict.filePath)
            val conflictContent = buildString {
                appendLine("<<<<<<< Your edit")
                append(conflict.localContent)
                if (!conflict.localContent.endsWith("\n")) appendLine()
                appendLine("=======")
                val diskSideText = conflict.diskBlockContent
                    ?: "${conflict.diskContent.take(200)} (no matching section found — showing file excerpt)"
                append(diskSideText)
                if (!diskSideText.endsWith("\n")) appendLine()
                append(">>>>>>> Disk")
            }
            val blockUuid = conflict.editingBlockUuid ?: return@launch
            val blockResult = blockRepository.getBlockByUuid(blockUuid).first()
            val block = blockResult.getOrNull() ?: return@launch
            val updatedBlock = block.copy(content = conflictContent, updatedAt = kotlin.time.Clock.System.now())
            val saveResult = writeActor?.execute { blockRepository.saveBlock(updatedBlock) }
                ?: blockRepository.saveBlock(updatedBlock)
            saveResult.onLeft { error ->
                logger.error("manualResolve failed to save block $blockUuid: ${error.message}")
                sendSnackbar("Could not save your merge — try again (${error.message})")
                return@launch
            }
            // Focus the block so the user can start editing immediately
            requestEditBlock(blockUuid, 0)
            if (ConflictMarkerDetector.hasConflictMarkers(updatedBlock.content)) {
                sendSnackbar("Conflict markers inserted — remove <<<<<<<, =======, >>>>>>> to let \"${conflict.pageName}\" sync again")
            }
            clearPendingConflict(conflict.filePath)
        }
    }

    /**
     * Resolve disk conflict: preserve the user's content by appending it as a
     * new block on the page, then load the disk version.
     */
    @OptIn(DirectRepositoryWrite::class)
    fun saveAsNewBlock() {
        val conflict = _uiState.value.diskConflict ?: return
        if (conflict.localContent.isBlank()) {
            // Nothing to save — just accept disk version
            acceptDiskVersion()
            return
        }
        _uiState.update { it.copy(diskConflict = null) }
        scope.launch {
            // First reload from disk so the page structure is up-to-date
            graphLoader.parseAndSavePage(FilePath(conflict.filePath), conflict.diskContent, dev.stapler.stelekit.parsing.ParseMode.FULL)
            // Then append the user's content as a new block
            val now = kotlin.time.Clock.System.now()
            val lastBlockPos = blockRepository.getBlocksForPage(PageUuid(conflict.pageUuid)).first().getOrNull()?.maxByOrNull { it.position }?.position
            val newBlock = dev.stapler.stelekit.model.Block(
                uuid = BlockUuid(dev.stapler.stelekit.util.UuidGenerator.generateV7()),
                pageUuid = PageUuid(conflict.pageUuid),
                content = conflict.localContent,
                position = dev.stapler.stelekit.util.FractionalIndexing.generateKeyBetween(lastBlockPos, null),
                createdAt = now,
                updatedAt = now
            )
            val saveResult = writeActor?.execute { blockRepository.saveBlock(newBlock) }
                ?: blockRepository.saveBlock(newBlock)
            saveResult.onLeft { error ->
                logger.error("saveAsNewBlock failed to save new block for page ${conflict.pageUuid}: ${error.message}")
                sendSnackbar("Could not save your edit as a new block — try again (${error.message})")
                return@launch
            }
            // Persist the new block to disk
            blockStateManager?.savePageNow(conflict.pageUuid)
            clearPendingConflict(conflict.filePath)
        }
    }

    /**
     * Stop the auto-save processor
     */
    fun stopAutoSave() {
        graphWriter.stopAutoSave()
        logger.info("Auto-save stopped")
    }

    fun toggleSidebar() {
        _uiState.update { it.copy(sidebarExpanded = !it.sidebarExpanded) }
        updateCommands()
    }

    fun toggleRightSidebar() {
        _uiState.update { it.copy(rightSidebarExpanded = !it.rightSidebarExpanded) }
        updateCommands()
    }

    fun setSettingsVisible(visible: Boolean) {
        _uiState.update { it.copy(settingsVisible = visible, pluginsSettingsRequested = false) }
    }

    /** Opens Settings on the Plugins page, scrolled to the plugin switches. */
    fun showPluginsSettings() {
        _uiState.update { it.copy(settingsVisible = true, pluginsSettingsRequested = true) }
    }

    fun setCommandPaletteVisible(visible: Boolean) {
        _uiState.update { it.copy(commandPaletteVisible = visible) }
    }
    
    fun setSearchDialogVisible(visible: Boolean, initialQuery: String = "") {
        _uiState.update { it.copy(
            searchDialogVisible = visible,
            searchDialogInitialQuery = if (visible) initialQuery else ""
        )}
    }

    // ===== Share Dialog =====
    // Implementation lives in ShareExportCoordinator (see its class doc and
    // project_plans/stelekit-viewmodel-decomposition/plan.md, Phase 4). These forwarders
    // preserve StelekitViewModel's public API for existing call sites.

    /** Opens the share dialog. */
    fun showShareDialog() = shareExportCoordinator.showShareDialog()

    /** Closes the share dialog. */
    fun hideShareDialog() = shareExportCoordinator.hideShareDialog()

    /** Updates the share format selection (persists across dialog invocations in the session). */
    override fun setShareFormat(format: String) = shareExportCoordinator.setShareFormat(format)

    /** Updates the share scope selection (persists across dialog invocations in the session). */
    override fun setShareScope(scope: ShareScope) = shareExportCoordinator.setShareScope(scope)

    /** Sets the share dialog's link switch for this share only. */
    override fun setStripTrackingParams(enabled: Boolean) = shareExportCoordinator.setStripTrackingParams(enabled)

    /**
     * Resolve export content for any [ShareScope].
     *
     * Routes to the appropriate ExportService method based on scope.
     * Requires [journalFrom]/[journalTo] (non-null) when scope is [ShareScope.JournalRange].
     */
    override suspend fun resolveExportContent(
        shareScope: ShareScope,
        page: Page,
        allBlocks: List<Block>,
        selectedUuids: Set<String>,
        formatId: String,
        journalFrom: LocalDate?,
        journalTo: LocalDate?,
    ): Either<DomainError, String> = shareExportCoordinator.resolveExportContent(
        shareScope, page, allBlocks, selectedUuids, formatId, journalFrom, journalTo,
    )

    /** Exports the resolved scope content to the clipboard. Errors surface via [notificationManager]. */
    override fun exportScopeToClipboard(
        shareScope: ShareScope,
        page: Page,
        allBlocks: List<Block>,
        selectedUuids: Set<String>,
        formatId: String,
        journalFrom: LocalDate?,
        journalTo: LocalDate?,
        onDone: () -> Unit,
    ) = shareExportCoordinator.exportScopeToClipboard(
        shareScope, page, allBlocks, selectedUuids, formatId, journalFrom, journalTo, onDone,
    )

    /** Launches Google OAuth in the ViewModel scope, updates [AppState.shareIsGoogleAuthenticated] on completion. */
    override fun launchGoogleAuth(manager: GoogleAuthManager) = shareExportCoordinator.launchGoogleAuth(manager)

    /** Re-queries auth state from [manager] and syncs to [AppState]. Call when the dialog opens. */
    override fun refreshShareGoogleAuthState(manager: GoogleAuthManager) =
        shareExportCoordinator.refreshShareGoogleAuthState(manager)

    /** Sets the journal date range for a [ShareScope.JournalRange] export. */
    fun setShareJournalDateRange(from: LocalDate?, to: LocalDate?) =
        shareExportCoordinator.setShareJournalDateRange(from, to)

    /**
     * Exports the current page as HTML and uploads it to Google Docs.
     * Runs on the ViewModel's own scope (never rememberCoroutineScope — that scope
     * is cancelled when the composable leaves composition).
     * On success: opens the created document in the browser.
     * On error: shows a snackbar notification.
     */
    override fun shareToGoogleDocs(
        shareScope: ShareScope,
        page: Page,
        allBlocks: List<Block>,
        selectedUuids: Set<String>,
        driveClient: dev.stapler.stelekit.platform.google.DriveUploader,
        journalFrom: LocalDate?,
        journalTo: LocalDate?,
    ) = shareExportCoordinator.shareToGoogleDocs(
        shareScope, page, allBlocks, selectedUuids, driveClient, journalFrom, journalTo,
    )

    fun setThemeMode(mode: StelekitThemeMode) {
        _uiState.update { it.copy(themeMode = mode) }
        updateCommands()
    }

    fun setLanguage(language: Language) {
        _uiState.update { it.copy(language = language) }
    }

    fun setOnboardingCompleted(completed: Boolean) {
        platformSettings.putBoolean("onboardingCompleted", completed)
        _uiState.update { it.copy(onboardingCompleted = completed) }
    }

    /** For leaving onboarding without picking a folder: if `init` skipped the load, start it here. */
    fun finishOnboarding() {
        setOnboardingCompleted(true)
        if (loadStarted) return // "Switch Graph" reopens onboarding over a graph that is already loaded
        if (graphLoadDeferred()) return // a locked vault graph loads on unlock
        val path = _uiState.value.currentGraphPath
        if (path != null) loadGraph(path) else _uiState.update { it.copy(isLoading = false) }
    }

    fun setStatusMessage(message: String) {
        _uiState.update { it.copy(statusMessage = message) }
    }

    private val _snackbarEvents = Channel<String>(Channel.BUFFERED)
    val snackbarEvents: Flow<String> = _snackbarEvents.receiveAsFlow()

    override fun sendSnackbar(message: String) {
        val result = _snackbarEvents.trySend(message)
        if (!result.isSuccess) logger.warn("sendSnackbar: channel full, message dropped: $message")
    }

    fun toggleDebugMode() {
        _uiState.update { state ->
            val newDebugMode = !state.isDebugMode
            state.copy(
                isDebugMode = newDebugMode,
                // Opening debug mode also opens the debug menu (when debug builds only).
                // Turning debug mode off closes the menu to leave a clean state.
                isDebugMenuVisible = if (newDebugMode && dev.stapler.stelekit.performance.DebugBuildConfig.isDebugBuild) true else false
            )
        }
    }

    /** Backing store for the Settings dialog's image-annotator toggles. */
    val annotatorSettings: Settings get() = platformSettings

    /** Persisted table display preferences; shared by the Settings dialog and every rendered table. */
    val tablePreferences: dev.stapler.stelekit.ui.components.TablePreferences =
        dev.stapler.stelekit.ui.components.TablePreferences(platformSettings)

    /** Page density: the persisted choice and the one path that changes it. */
    val densityController: dev.stapler.stelekit.ui.density.DensityController =
        dev.stapler.stelekit.ui.density.DensityController(platformSettings, notify = ::sendSnackbar)

    fun setLeftHanded(value: Boolean) {
        platformSettings.putBoolean("isLeftHanded", value)
        _uiState.update { it.copy(isLeftHanded = value) }
    }

    fun setLibsqlDriverEnabled(value: Boolean) {
        platformSettings.putBoolean("db.libsql.enabled", value)
        _uiState.update { it.copy(isLibsqlDriverEnabled = value) }
    }

    fun setMcpServerEnabled(value: Boolean) {
        platformSettings.putBoolean("mcp.server.enabled", value)
        _uiState.update { it.copy(mcpServerEnabled = value) }
    }

    /** Sets/clears the MCP bind-failure banner's message (graph-mcp-server Task 4.1.3e). */
    fun setMcpBindFailureMessage(message: String?) {
        _uiState.update { it.copy(mcpBindFailureMessage = message) }
    }

    private val _mcpRetryRequests = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Emits when the user taps Retry on the MCP bind-failure banner; `McpServerController` collects it. */
    val mcpRetryRequests: kotlinx.coroutines.flow.SharedFlow<Unit> = _mcpRetryRequests

    fun requestMcpRetry() {
        _mcpRetryRequests.tryEmit(Unit)
    }

    /** Dismisses the MCP bind-failure banner without retrying. */
    fun dismissMcpBindFailureBanner() {
        _uiState.update { it.copy(mcpBindFailureMessage = null) }
    }

    fun showDebugMenu() {
        if (!dev.stapler.stelekit.performance.DebugBuildConfig.isDebugBuild) return
        _uiState.update { it.copy(isDebugMenuVisible = true) }
    }

    fun dismissDebugMenu() {
        _uiState.update { it.copy(isDebugMenuVisible = false) }
    }

    fun onDebugMenuStateChange(state: dev.stapler.stelekit.performance.DebugMenuState) {
        scope.launch(PlatformDispatcher.DB) {
            debugFlagRepository?.saveDebugMenuState(state)
        }
    }

    /**
     * Assembles a bug report JSON string and returns it.
     * Returns null if [BugReportBuilder] is not wired (non-debug builds).
     */
    fun exportBugReport(reproductionSteps: String = ""): String? =
        bugReportBuilder?.buildJson(reproductionSteps)


    /**
     * Execute a command by ID.
     *
     * Phase H (rich-editing-experience, ADR-001/Epic H.2.1): the legacy `"block.toggle-todo"`
     * id (sourced from the `EssentialCommands`/`CommandManager` bridge via
     * [getAvailableCommands]) used to silently discard its computed [CommandResult] here —
     * selecting "Toggle Todo" from the palette appeared to work but never actually mutated block
     * content (features.md §2 — the "wired-looking but silently non-functional" trap this
     * project exists partly to eliminate). This is now intercepted BEFORE ever reaching
     * [CommandManagerCoordinator]'s delegate `CommandManager.executeCommand()`, calling the real `requestTodoToggle()` ->
     * `applyTodoToggle` mutation (Phase C.1) instead.
     *
     * The `"block.toggle-todo"` `EssentialCommands` entry is ALSO hidden from the palette
     * (`EssentialCommands.kt`'s `BlockCommands.toggleTodo.config.hidden = true`) since Phase F.2
     * already ships a working, canonically-named `"format.toggle-todo"` entry in
     * [updateCommands] below — shipping both would put two identical "Toggle Todo" rows (same
     * Ctrl+Enter shortcut) in the palette simultaneously. This interception therefore exists as
     * a defensive correctness fix (in case something still invokes
     * `executeCommand("block.toggle-todo")` directly) rather than to serve a currently-visible
     * palette row.
     */
    suspend fun executeCommand(commandId: String, context: CommandContext = CommandContext()): CommandResult =
        commandCoordinator.executeCommand(commandId, context)

    /**
     * Get available commands for current context
     */
    suspend fun getAvailableCommands(): List<EditorCommand> {
        val context = CommandContext(
            currentPageId = _uiState.value.currentPage?.uuid?.value,
            currentBlockId = _uiState.value.currentPage?.uuid?.value // This would be updated by actual editor
        )
        return commandCoordinator.getAvailableCommands(context)
    }

    fun newSectionJournalForToday(sectionId: String) = sectionManagementCoordinator.newSectionJournalForToday(sectionId)

    private fun updateCommands() {
        scope.launch {
            try {
                val availableCommands = getAvailableCommands()
                val legacyCommands = availableCommands.map { cmd ->
                    Command(cmd.id, cmd.label, cmd.shortcut) {
                        val attachCallback = attachImageCallback
                        if (cmd.id == "media.image" && attachCallback != null) {
                            attachCallback()
                        } else {
                            scope.launch {
                                executeCommand(cmd.id)
                            }
                        }
                    }
                }.toMutableList()

                blockStateManager?.let { bsm ->
                    legacyCommands += buildFormatCommands(bsm)
                }

                // Add rename/export commands only when a non-journal page is open
                val currentPage = _uiState.value.currentPage
                if (currentPage != null && !currentPage.isJournal) {
                    legacyCommands += Command(
                        id = "page.rename",
                        label = "Rename page",
                        shortcut = null,
                        action = { showRenameDialog(currentPage) }
                    )
                }

                if (currentPage != null) {
                    legacyCommands += Command(
                        id = "export.page.markdown",
                        label = "Export page as Markdown",
                        shortcut = "Ctrl+Shift+E",
                        action = { exportPage("markdown") }
                    )
                    legacyCommands += Command(
                        id = "export.page.plain-text",
                        label = "Export page as Plain Text",
                        action = { exportPage("plain-text") }
                    )
                    legacyCommands += Command(
                        id = "export.page.html",
                        label = "Export page as HTML",
                        action = { exportPage("html") }
                    )
                    legacyCommands += Command(
                        id = "export.page.json",
                        label = "Export page as JSON",
                        action = { exportPage("json") }
                    )
                }

                dev.stapler.stelekit.ui.density.PageDensityFormat.entries.forEach { format ->
                    legacyCommands += Command(
                        id = "density.${format.name.lowercase()}",
                        label = "Page density: ${format.label}",
                        shortcut = null,
                        action = {
                            densityController.requestFormat(format, dev.stapler.stelekit.ui.density.DensityTrigger.COMMAND_PALETTE)
                        }
                    )
                }

                legacyCommands += Command(
                    id = "global-unlinked-refs",
                    label = "Open Unlinked References",
                    shortcut = null,
                    action = { navigateTo(Screen.GlobalUnlinkedReferences) }
                )

                legacyCommands += NavCommands.build(
                    navigate = { navigateTo(it) },
                    openGitSetup = { openGitSetup() },
                ).filter { cmd -> legacyCommands.none { it.id == cmd.id } }

                if (_uiState.value.currentGraphPath != null) {
                    legacyCommands += Command(
                        id = "import.paste-text",
                        label = "Import text as new page",
                        shortcut = null,
                        action = { navigateTo(Screen.Import) }
                    )
                }

                val manifestForCmd = _uiState.value.currentManifest
                if (manifestForCmd != null && manifestForCmd.sections.isNotEmpty()) {
                    val sectionStatesForCmd = _uiState.value.currentSectionStates
                    val activeSectionsForSwitch = manifestForCmd.sections.filter { section ->
                        (sectionStatesForCmd[section.id] ?: SectionState.ACTIVE) == SectionState.ACTIVE
                    }
                    for (section in activeSectionsForSwitch) {
                        legacyCommands += Command(
                            id = "journal.new.${section.id}",
                            label = "New ${section.displayName} journal for today",
                            shortcut = null,
                            action = { newSectionJournalForToday(section.id) }
                        )
                    }
                    if (activeSectionsForSwitch.isNotEmpty()) {
                        legacyCommands += Command(
                            id = "journal.switch-context",
                            label = "Switch journal context",
                            shortcut = null,
                            action = { _uiState.update { it.copy(sectionQuickToggleVisible = true) } }
                        )
                    }
                }

                _uiState.update { it.copy(commands = legacyCommands) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.error("Failed to update commands", e)
            }
        }
    }

    /**
     * Epic F.2 (Story F.2.1): format/structural command-palette entries. Story F.1.1's
     * empirical spike (CommandPaletteFocusRetentionTest) recorded PASS for both
     * FormatAction.BOLD and requestTodoToggle() dispatched while CommandPalette is
     * open, so these entries use the existing requestFormat/requestTodoToggle
     * SharedFlow path unchanged (no bypass fix was required). blockStateManager is
     * already a ViewModel-level field (Task F.2.1a) — requestFormat/requestTodoToggle
     * route to whichever block currently has isEditing == true via BlockItem's
     * LaunchedEffect(isEditing, formatEvents)/(isEditing, todoToggleEvents) collectors;
     * calling either when no block is being edited is a harmless no-op.
     *
     * "Toggle Todo" is filed under a distinct id ("format.toggle-todo") rather than the
     * legacy "block.toggle-todo" id. Phase H (ADR-001, Epic H.2.1 — DONE): the legacy
     * id's handling in executeCommand() above is now repointed to this same
     * requestTodoToggle() path, AND EssentialCommands.kt's "block.toggle-todo" entry
     * is hidden from getAvailableCommands() (config.hidden = true) — so only this one
     * "format.toggle-todo" row ever appears in the palette; the legacy id can never
     * reach here as a second, duplicate row.
     */
    private fun buildFormatCommands(blockStateManager: BlockStateManager): List<Command> {
        val formatCommands = listOf(
            FormatAction.BOLD to "Format: Bold",
            FormatAction.ITALIC to "Format: Italic",
            FormatAction.STRIKETHROUGH to "Format: Strikethrough",
            FormatAction.HIGHLIGHT to "Format: Highlight",
            FormatAction.CODE to "Format: Code",
            FormatAction.LINK to "Format: Link",
            FormatAction.QUOTE to "Format: Quote",
            FormatAction.NUMBERED_LIST to "Format: Numbered List",
            FormatAction.HEADING to "Format: Heading",
            FormatAction.CODE_BLOCK to "Format: Code Block",
            FormatAction.TABLE_INSERT to "Format: Table",
        )
        val commands = formatCommands.map { (action, label) ->
            Command(
                id = "format.${action.name.lowercase()}",
                label = label,
                shortcut = ShortcutTable.forAction(action),
                action = { blockStateManager.requestFormat(action) }
            )
        }.toMutableList()
        commands += Command(
            id = "format.toggle-todo",
            label = "Format: Toggle Todo",
            shortcut = ShortcutTable.TODO_TOGGLE,
            action = { blockStateManager.requestTodoToggle() }
        )
        return commands
    }

    /**
     * Search pages for autocomplete
     */
    override fun searchPages(query: String): Flow<List<SearchResultItem>> {
        val request = SearchRequest(
            query = query,
            scope = SearchScope.PAGES_ONLY,
            dataTypes = setOf(DataType.TITLES),
            limit = 10,
        )
        return searchRepository.searchWithFilters(request).map {
            val searchResult = it.getOrNull()
            if (searchResult != null) {
                val items = mutableListOf<SearchResultItem>()
                // Add Pages
                if (searchResult.pages.isNotEmpty()) {
                    items.addAll(searchResult.pages.map { SearchResultItem.PageItem(it) })
                }
                
                // Add "Create Page" option at the top if no exact match
                val exactMatch = items.any { it is SearchResultItem.PageItem && it.page.name.equals(query, ignoreCase = true) }
                if (!exactMatch && query.isNotBlank()) {
                    items.add(0, SearchResultItem.CreatePageItem(query))
                }
                items
            } else {
                emptyList()
            }
        }
    }

    fun savePendingChanges() {
        scope.launch {
            blockStateManager?.flush()
        }
    }

    /**
     * Flush pending writes, null out CryptoLayer references, and lock the vault.
     * Launched on the ViewModel's own scope to avoid [ForgottenCoroutineScopeException]
     * when called from a lifecycle observer that may fire after composition teardown.
     */
    fun flushAndLockVault(graphLoader: GraphLoaderPort, graphWriter: GraphWriterPort, vaultManager: VaultManager) {
        scope.launch {
            blockStateManager?.flush()  // drain in-memory block edits before DEK is zeroed
            graphWriter.flush()
            // closeAndClearCryptoLayer() zeroes the CryptoLayer's owned DEK copy before nulling
            // the port's reference, independently of session.dek that vaultManager.lock() zeroes.
            graphLoader.closeAndClearCryptoLayer()
            graphWriter.closeAndClearCryptoLayer()
            vaultManager.lock()
        }
    }

    // ===== Export =====
    // Implementation lives in ShareExportCoordinator (see its class doc and
    // project_plans/stelekit-viewmodel-decomposition/plan.md, Phase 4). These forwarders
    // preserve StelekitViewModel's public API for existing call sites.

    /**
     * Injects the platform-specific [ClipboardProvider] so export operations can write
     * to the system clipboard. Called once from the composable root after construction.
     */
    fun setClipboardProvider(provider: ClipboardProvider) = shareExportCoordinator.setClipboardProvider(provider)

    /**
     * Exports the current page to [formatId] and copies the result to the clipboard.
     * No-op when there is no current page or no [ExportService] configured.
     */
    override fun exportPage(formatId: String) = shareExportCoordinator.exportPage(formatId)

    /**
     * Exports the currently selected blocks (and their subtrees) to [formatId].
     * Falls back to [exportPage] when no blocks are selected.
     */
    override fun exportSelectedBlocks(formatId: String) = shareExportCoordinator.exportSelectedBlocks(formatId)

    // ===== Rename Page =====

    override fun showRenameDialog(page: Page) {
        _uiState.update { it.copy(renameDialogPage = page, renameDialogBusy = false, renameDialogError = null) }
    }

    fun dismissRenameDialog() {
        _uiState.update { it.copy(renameDialogPage = null, renameDialogBusy = false, renameDialogError = null) }
    }

    fun renamePage(page: Page, newName: String): Job? {
        val trimmed = newName.trim()
        if (trimmed.isBlank() || trimmed == page.name) return null
        val graphPath = _uiState.value.currentNotesPath ?: return null
        return scope.launch {
            _uiState.update { it.copy(renameDialogBusy = true, renameDialogError = null) }
            // Guard: reject rename if a page with the target name already exists.
            val existing = pageRepository.getPageByName(trimmed).first().getOrNull()
            if (existing != null && existing.uuid != page.uuid) {
                _uiState.update { it.copy(renameDialogBusy = false, renameDialogError = "A page named \"$trimmed\" already exists") }
                return@launch
            }
            when (val result = backlinkRenamer.execute(page, trimmed, graphPath)) {
                is RenameResult.Success -> {
                    val renamedPage = page.copy(name = trimmed)
                    _uiState.update { state ->
                        val updatedHistory = state.navigationHistory.map { screen ->
                            if (screen is Screen.PageView && screen.page.uuid == page.uuid) {
                                Screen.PageView(renamedPage)
                            } else screen
                        }
                        state.copy(
                            renameDialogPage = null,
                            renameDialogBusy = false,
                            renameDialogError = null,
                            currentScreen = if (state.currentScreen is Screen.PageView &&
                                state.currentScreen.page.uuid == page.uuid
                            ) Screen.PageView(renamedPage) else state.currentScreen,
                            currentPage = if (state.currentPage?.uuid == page.uuid) renamedPage else state.currentPage,
                            navigationHistory = updatedHistory,
                            statusMessage = "Renamed '${page.name}' → '$trimmed'"
                        )
                    }
                    val linkWord = if (result.updatedBlockCount == 1) "link" else "links"
                    notificationManager?.show("Renamed \"${page.name}\" → \"$trimmed\" (${result.updatedBlockCount} $linkWord updated)")
                    // The rename moved the file to a new path — any conflict deferred against the
                    // old path can never be resolved by navigating to it again (that path is gone),
                    // so drop it rather than leave an orphaned entry in the sidebar/All Pages count.
                    page.filePath?.takeIf { it.isNotBlank() }?.let { oldPath -> clearPendingConflict(oldPath) }
                    // Refresh page lists so sidebar and AllPages reflect the new name
                    loadMoreRegularPages(reset = true)
                }
                is RenameResult.Failure -> {
                    _uiState.update { it.copy(
                        renameDialogBusy = false,
                        renameDialogError = result.error.message ?: "Rename failed"
                    ) }
                }
            }
        }
    }

    private var midnightWatcherJob: kotlinx.coroutines.Job? = null
    private var lastJournalDate: kotlinx.datetime.LocalDate? = null

    internal fun millisUntilNextMidnight(clock: Clock = Clock.System): Long {
        val tz = TimeZone.currentSystemDefault()
        val now = clock.now()
        val today = now.toLocalDateTime(tz).date
        val tomorrowMidnight = today.plus(1, DateTimeUnit.DAY).atStartOfDayIn(tz)
        return (tomorrowMidnight - now).inWholeMilliseconds.coerceAtLeast(MIN_MIDNIGHT_DELAY_MS)
    }

    /**
     * Repairs `https://[[Name]].tld` blocks left by the old auto-linker, once per graph path
     * (the flag is only set after a clean run, so a partial failure retries next load).
     * Runs after full indexing so every page's blocks are in the DB.
     */
    internal suspend fun runUrlLinkRepairOnce(path: String) {
        val actor = writeActor ?: return
        val key = dev.stapler.stelekit.db.UrlLinkRepairService.settingsKey(path)
        if (platformSettings.getBoolean(key, false)) return
        val report = dev.stapler.stelekit.db.UrlLinkRepairService(blockRepository, pageRepository, actor, graphWriter)
            .run(dev.stapler.stelekit.model.EffectiveNotesPath(path))
        report.fold(
            { e -> logger.warn("URL link repair failed, will retry next load: ${e.message}") },
            { r ->
                logger.info("URL link repair: scanned=${r.candidatesScanned} repaired=${r.blocksRepaired} pages=${r.pagesRewritten} failures=${r.failures}")
                if (r.clean) platformSettings.putBoolean(key, true)
            },
        )
    }

    internal fun startMidnightBoundaryWatcher(clock: Clock = Clock.System) {
        midnightWatcherJob?.cancel()
        midnightWatcherJob = scope.launch(CoroutineName("midnight-boundary-watcher")) {
            // Seed lastJournalDate from startup before entering the loop, so the first
            // midnight crossing skips if today's journal was already created at startup.
            val tz = TimeZone.currentSystemDefault()
            lastJournalDate = clock.now().toLocalDateTime(tz).date
            while (isActive) {
                val delayMs = millisUntilNextMidnight(clock)
                logger.info("Next journal boundary check in ${delayMs / 1000}s")
                delay(delayMs)
                val today = clock.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
                if (today == lastJournalDate) continue
                logger.info("Day boundary crossed — ensuring today's journal exists")
                try {
                    journalService.ensureTodayJournal()
                    lastJournalDate = today
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.error("ensureTodayJournal failed at midnight boundary: ${e.message}")
                }
            }
        }
    }

    // ===== Section Management =====
    // Implementation lives in SectionManagementCoordinator (see its class doc and
    // project_plans/stelekit-viewmodel-decomposition/plan.md Phase 1). These are thin forwarding
    // methods kept here because Compose call sites (GraphDialogLayer, ScreenRouter,
    // GraphContentLeftSidebar) and businessTest files invoke them by name on StelekitViewModel.

    fun movePageToSection(page: Page, sectionId: String) =
        sectionManagementCoordinator.movePageToSection(page, sectionId)

    fun createSection(
        id: String,
        displayName: String,
        color: String?,
        pagePathPrefix: String,
        journalPathPrefix: String,
    ) = sectionManagementCoordinator.createSection(id, displayName, color, pagePathPrefix, journalPathPrefix)

    fun renameSection(id: String, newDisplayName: String) =
        sectionManagementCoordinator.renameSection(id, newDisplayName)

    fun deleteSection(id: String) = sectionManagementCoordinator.deleteSection(id)

    fun setDefaultSection(sectionId: String) = sectionManagementCoordinator.setDefaultSection(sectionId)

    fun setSectionState(sectionId: String, state: SectionState) =
        sectionManagementCoordinator.setSectionState(sectionId, state)

    fun setSectionStates(states: Map<String, SectionState>) =
        sectionManagementCoordinator.setSectionStates(states)

    fun completeDeviceSetup(defaultSection: String, sectionStates: Map<String, SectionState>) =
        sectionManagementCoordinator.completeDeviceSetup(defaultSection, sectionStates)

    fun showSectionPicker(page: Page) = sectionManagementCoordinator.showSectionPicker(page)

    fun dismissSectionPicker() = sectionManagementCoordinator.dismissSectionPicker()

    fun setSectionQuickToggleVisible(visible: Boolean) =
        sectionManagementCoordinator.setSectionQuickToggleVisible(visible)

    companion object {
        private const val MAC_OS_NAME = "mac"
        private const val WEB_PLATFORM_NAME = "browser"
        private val TOUCH_PLATFORM_NAMES = listOf("android", "ios")
        private const val IOS_PLATFORM_NAME = "ios"

        private const val CACHED_GRAPH_PATH_KEY = "cached_graph_path"
        private const val WIPE_WATCHDOG_INTERVAL_MS = 10_000L
        private const val MIN_MIDNIGHT_DELAY_MS = 1_000L
    }
}

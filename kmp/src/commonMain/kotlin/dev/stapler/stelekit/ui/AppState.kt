package dev.stapler.stelekit.ui

import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.datetime.LocalDate
import dev.stapler.stelekit.db.DiskConflictBlockMatcher
import dev.stapler.stelekit.docs.AllPagesDocs
import dev.stapler.stelekit.docs.FlashcardsDocs
import dev.stapler.stelekit.docs.GlobalUnlinkedReferencesDocs
import dev.stapler.stelekit.docs.HelpExempt
import dev.stapler.stelekit.docs.HelpPage
import dev.stapler.stelekit.docs.JournalsDocs
import dev.stapler.stelekit.docs.PageViewDocs
import dev.stapler.stelekit.git.model.GitConfig
import dev.stapler.stelekit.git.model.SyncState
import dev.stapler.stelekit.model.BlockUuid
import dev.stapler.stelekit.model.GraphInfo
import dev.stapler.stelekit.model.ImageAnnotationUuid
import dev.stapler.stelekit.vault.VaultError
import dev.stapler.stelekit.vault.VaultNamespace
import dev.stapler.stelekit.asset.AssetUuid
import dev.stapler.stelekit.model.Page
import dev.stapler.stelekit.model.SectionId
import dev.stapler.stelekit.sections.SectionManifest
import dev.stapler.stelekit.sections.SectionState
import dev.stapler.stelekit.ui.theme.StelekitThemeMode
import dev.stapler.stelekit.ui.i18n.Language
import dev.stapler.stelekit.ui.library.LibraryFilter
import dev.stapler.stelekit.model.EffectiveNotesPath

/** Vault unlock state for paranoid-mode graphs. */
sealed interface VaultState {
    data object Locked : VaultState
    data object Unlocking : VaultState
    data class Unlocked(val namespace: VaultNamespace) : VaultState
    data class Error(val error: VaultError) : VaultState
}

sealed class Screen {
    @HelpPage(docs = JournalsDocs::class)
    data object Journals : Screen()

    @HelpPage(docs = FlashcardsDocs::class)
    data object Flashcards : Screen()

    @HelpPage(docs = AllPagesDocs::class)
    data class AllPages(val conflictsOnly: Boolean = false) : Screen()

    @HelpExempt(reason = "Internal diagnostics screen; developer tooling only, not reachable from user nav")
    data object LibraryStats : Screen()

    @HelpExempt(reason = "System surface shown automatically; users do not navigate to it deliberately")
    data object Notifications : Screen()

    @HelpExempt(reason = "Status surface for downloads and clones; reached from the overflow menu")
    data object BackgroundJobs : Screen()

    @HelpExempt(reason = "Developer log viewer; reachable only from debug menu")
    data class Logs(val initialFilter: String? = null) : Screen()

    @HelpExempt(reason = "Developer profiling screen; reachable only from debug menu")
    data object Performance : Screen()

    @HelpExempt(reason = "Developer console; reachable only while developer mode is on")
    data object Console : Screen()

    @HelpPage(docs = GlobalUnlinkedReferencesDocs::class)
    data object GlobalUnlinkedReferences : Screen()

    @HelpExempt(reason = "Transient wizard step shown during onboarding; not a standing navigation destination")
    data object Import : Screen()

    @HelpExempt(reason = "Shown programmatically when opening a paranoid-mode graph; not a user-initiated nav destination")
    data object VaultUnlock : Screen()

    @HelpPage(docs = PageViewDocs::class)
    data class PageView(val page: Page) : Screen()

    /** The one destination for every photo and file (ADR-006): filters, sort, search. */
    @HelpExempt(reason = "Library help page is tracked with the Library docs follow-up; reachable from the nav Graph section")
    data class Library(
        val initialSearch: String? = null,
        val initialFilter: LibraryFilter? = null,
    ) : Screen()

    /** Redirect alias kept one release; [StelekitViewModel.navigateTo] rewrites it to [Library] (annotated filter). */
    @HelpExempt(reason = "Redirect alias to Library; never shown")
    data object Gallery : Screen()

    /** Redirect alias kept one release; [StelekitViewModel.navigateTo] rewrites it to [Library] (search). */
    @HelpExempt(reason = "Redirect alias to Library; never shown")
    data class AssetBrowser(val initialSearch: String? = null) : Screen()

    /** Home-project sketch editor; reachable only while the `homeSketch` flag is on. */
    @HelpExempt(reason = "gated behind homeSketch; documented in the demo graph on graduation")
    data class Sketch(val projectUuid: String? = null) : Screen()

    /** Google Drive file browser, opened from Settings > Google Account > Browse Drive. */
    @HelpExempt(reason = "Opened from Settings > Google Account; not a primary navigation destination")
    data object DriveBrowser : Screen()

    /** Detail view for a single asset. */
    @HelpExempt(reason = "Opened by tapping an asset in the browser; not a primary nav destination")
    data class AssetDetail(val assetUuid: AssetUuid) : Screen()

    /**
     * Annotation editor for a single image annotation.
     *
     * [imageAnnotationUuid] is the UUID of the [ImageAnnotation] to open.
     * [pageUuid] is the UUID of the page that owns the block — used for "Go to page" navigation.
     */
    @HelpExempt(reason = "Entered via image tap, not from sidebar nav; advanced feature for image annotation")
    data class AnnotationEditor(
        val imageAnnotationUuid: ImageAnnotationUuid,
        val pageUuid: String? = null,
    ) : Screen()
}

data class AppState(
    val sidebarExpanded: Boolean = false,
    /** Phone "More" sheet (grouped nav, plan D.4); desktop and tablets keep the sidebar. */
    val moreSheetOpen: Boolean = false,
    val rightSidebarExpanded: Boolean = false,
    val settingsVisible: Boolean = false,
    val isLoading: Boolean = false,
    val isContentFetching: Boolean = false,
    val isFullyLoaded: Boolean = false,  // True when all background loading is complete
    val themeMode: StelekitThemeMode = StelekitThemeMode.SYSTEM,
    val language: Language = Language.ENGLISH,
    val onboardingCompleted: Boolean = false,
    val currentScreen: Screen = Screen.Journals,
    val currentPage: Page? = null,
    val currentGraphPath: String? = null,
    val commandPaletteVisible: Boolean = false,
    val searchDialogVisible: Boolean = false,
    val searchDialogInitialQuery: String = "",
    val commands: List<Command> = emptyList(),
    val statusMessage: String = "Ready",
    // Navigation history for forward/back navigation
    val navigationHistory: List<Screen> = listOf(Screen.Journals),
    val historyIndex: Int = 0,
    // Derived/Cached page lists for UI
    val regularPages: List<Page> = emptyList(),
    val regularPagesOffset: Int = 0,
    val hasMoreRegularPages: Boolean = true,
    val isLoadingMorePages: Boolean = false,
    val journalPages: List<Page> = emptyList(),
    val favoritePages: List<Page> = emptyList(),
    val recentPages: List<Page> = emptyList(),
    val editingBlockId: BlockUuid? = null,
    val editingCursorIndex: Int? = null,
    // Debug settings
    val isDebugMode: Boolean = false,
    val isDebugMenuVisible: Boolean = false,
    // Accessibility
    val isLeftHanded: Boolean = false,
    // Developer flags
    val isLibsqlDriverEnabled: Boolean = false,
    // graph-mcp-server: off unless the user explicitly opts in — zero new runtime behavior
    // (no socket, no launcher) when false.
    val mcpServerEnabled: Boolean = false,
    // Non-null while McpServerController's most recent bind attempt failed (e.g. a stale
    // socket from an unclean shutdown); cleared on the next successful start or on dismiss.
    val mcpBindFailureMessage: String? = null,
    // Multi-graph support
    val currentGraphId: String? = null,
    val currentGraphName: String = "",
    val availableGraphs: List<GraphInfo> = emptyList(),
    val isGraphSwitching: Boolean = false,
    // Disk conflict — non-null when a file-watcher change was detected while editing
    val diskConflict: DiskConflict? = null,
    // Pending conflicts — files changed externally while the user was on a different page.
    // Keyed by filePath; shown as a dialog when the user next navigates to that page.
    val pendingConflicts: Map<String, PendingConflict> = emptyMap(),
    // Fatal error — non-null when a Throwable-level crash was caught and converted to a
    // recoverable state. Shown on the error report screen so the user can copy the message.
    val fatalError: String? = null,
    // Rename dialog — non-null when the rename dialog is open for a specific page
    val renameDialogPage: Page? = null,
    val renameDialogBusy: Boolean = false,
    val renameDialogError: String? = null,
    // Git sync state
    val syncState: SyncState = SyncState.Idle,
    val gitConfig: GitConfig? = null,
    val gitSetupVisible: Boolean = false,
    val gitSetupInitialStep: Int = 1,
    val gitSetupOpenForClone: Boolean = false,
    // LLM provider settings — mirrors gitSetupVisible/openGitSetup()/dismissGitSetup() (Epic 6
    // Story 6.1). Drives direct-open + auto-selection of the "AI Providers" settings category.
    val llmProviderSettingsVisible: Boolean = false,
    // Opens Settings directly on Plugins, scrolled to the switches (the Assets "Turn on" button).
    val pluginsSettingsRequested: Boolean = false,
    val conflictResolutionVisible: Boolean = false,
    // Full-screen line-diff view for a disk conflict, reached via DiskConflictDialog's
    // "View full comparison" button. Does not clear diskConflict — only suppresses the
    // AlertDialog's rendering while true (see GraphDialogLayer).
    val diskConflictViewFullVisible: Boolean = false,
    val journalMergeReviewVisible: Boolean = false,
    // Configured git branch missing on the remote: repair sheet, and the review shown before the
    // first sync of a repaired branch. Opened from the sync badge; neither auto-opens.
    val branchRepairVisible: Boolean = false,
    val firstSyncReviewVisible: Boolean = false,
    /** The standalone sync status sheet (chip, Settings, banner and notification taps); [syncStatusNotice] is shown above it. */
    val syncStatusSheetVisible: Boolean = false,
    val syncStatusNotice: String? = null,
    /** The "unfinished merge" detail dialog (abort path) opened from the sync badge or the first-sync review. */
    val repairNeededVisible: Boolean = false,
    /** The mass-deletion typed-count confirm opened from the sync badge or the first-sync review. */
    val massChangeConfirmVisible: Boolean = false,
    // LLM suggestion inbox — mirrors journalMergeReviewVisible's shape. Set true when
    // LlmSuggestionInbox.pendingForGraph(currentGraphId) becomes non-empty; NOT auto-dismissed
    // when it becomes empty via accept/reject (same "do NOT auto-dismiss" rule as journal merge).
    val llmSuggestionReviewVisible: Boolean = false,
    // Count of pending suggestions in the LLM inbox whose sourceProviderId starts with "mcp:" —
    // surfaced as a sidebar badge and a Settings-panel counter so an MCP-sourced proposal doesn't
    // silently disappear if the review screen isn't open (graph-mcp-server Story 3.2.2).
    val pendingMcpSuggestionCount: Int = 0,
    // Export in-flight: true while an exportPage/exportSelectedBlocks coroutine is running
    val isExporting: Boolean = false,
    // Share dialog state
    val shareDialogVisible: Boolean = false,
    val shareFormat: String = "markdown",
    val shareScope: ShareScope = ShareScope.CurrentPage,
    val shareJournalFromDate: LocalDate? = null,
    val shareJournalToDate: LocalDate? = null,
    val shareIsGoogleAuthenticated: Boolean = false,
    val shareGoogleEmail: String? = null,
    /** The share dialog's link switch; each opening starts from the app-wide setting. */
    val shareStripTrackingParams: Boolean = true,
    val isExportingToDrive: Boolean = false,
    // Section support
    val currentManifest: SectionManifest? = null,
    val currentSectionStates: Map<String, SectionState> = emptyMap(),
    val defaultSection: SectionId = SectionId.Global,
    val deviceSetupComplete: Boolean = false,
    val sectionPickerVisible: Boolean = false,
    val sectionPickerPage: Page? = null,
    val deviceSetupWizardVisible: Boolean = false,
    val sectionQuickToggleVisible: Boolean = false,
    val wikiSubdirFixDialogVisible: Boolean = false,
) {
    val canGoBack: Boolean get() = historyIndex > 0
    val canGoForward: Boolean get() = historyIndex < navigationHistory.size - 1
    val hasSectionFilter: Boolean
        get() = currentManifest?.sections?.isNotEmpty() == true &&
            currentSectionStates.values.any { it != SectionState.ACTIVE }

    /**
     * File paths with an unresolved disk conflict — both deferred ([pendingConflicts]) and the
     * one whose dialog is currently open ([diskConflict]), so the sidebar indicator is never
     * momentarily wrong while a dialog is up. Single source of truth for the sidebar wiring in
     * `App.kt` and the corresponding test assertions.
     */
    val pendingConflictFilePaths: Set<String>
        get() = pendingConflicts.keys + listOfNotNull(diskConflict?.filePath)
}

/** Opens the global search dialog pre-filled with the given text. */
val LocalOpenSearchWithText = staticCompositionLocalOf<(String) -> Unit> { { _ -> } }

data class Command(
    val id: String,
    val label: String,
    val shortcut: String? = null,
    val action: () -> Unit
)

/**
 * Represents a conflict between the user's in-progress edits and an external
 * change detected on disk by the file watcher.
 *
 * The constructor is private: [ifReal] is the only way to build one, so a call site can
 * never surface a conflict dialog/banner without first passing
 * [DiskConflictBlockMatcher.hasRealConflict] — the false-positive class this closes is a bug
 * that recurred across many independent fixes because that check lived at each call site
 * instead of being required by the type itself.
 */
data class DiskConflict private constructor(
    val pageUuid: String,
    val pageName: String,
    val filePath: String,
    // Null when the pending-conflict page has no blocks yet — e.g. the auto-apply write in
    // observeExternalFileChanges() is fire-and-forget, so navigating to a brand-new page before
    // that write lands leaves checkAndShowPendingConflict() with no block to point at. Model this
    // as null rather than a sentinel so callers are forced to handle "no target block" explicitly.
    val editingBlockUuid: BlockUuid?,
    val localContent: String,
    val diskContent: String,
    val diskBlockContent: String? = null
) {
    companion object {
        /** Returns null when there is nothing to review — see the class doc comment. */
        fun ifReal(
            pageUuid: String,
            pageName: String,
            filePath: String,
            editingBlockUuid: BlockUuid?,
            localContent: String,
            diskContent: String,
            diskBlockContent: String?,
        ): DiskConflict? {
            if (!DiskConflictBlockMatcher.hasRealConflict(localContent, diskBlockContent)) return null
            return DiskConflict(pageUuid, pageName, filePath, editingBlockUuid, localContent, diskContent, diskBlockContent)
        }
    }
}

/**
 * A disk conflict detected while the user was NOT viewing the affected page. The disk
 * content is applied to the DB immediately (so it is never lost even if the user never
 * opens the page), but [previousContent] preserves what the first block held right before
 * that overwrite, so [DiskConflict] can still offer an undo/review affordance if the user
 * navigates to the page later.
 */
data class PendingConflict(
    val filePath: String,
    val pageName: String,
    val diskContent: String,
    val previousContent: String,
    val pageExistedLocally: Boolean,
)

/**
 * [AppState.currentGraphPath] as the typed notes folder. The UI stores it as a string, but it is always the
 * active graph's notes folder (see `GraphManager.mirrorActiveNotesPath`), so this is the one place that
 * string becomes an [EffectiveNotesPath] for page writers.
 */
val AppState.currentNotesPath: EffectiveNotesPath? get() = currentGraphPath?.let(::EffectiveNotesPath)

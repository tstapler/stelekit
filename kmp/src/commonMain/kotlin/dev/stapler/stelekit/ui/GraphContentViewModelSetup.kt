// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import dev.stapler.stelekit.export.ClipboardProvider
import dev.stapler.stelekit.export.ExportService
import dev.stapler.stelekit.export.BulletListExporter
import dev.stapler.stelekit.export.HtmlExporter
import dev.stapler.stelekit.export.JsonExporter
import dev.stapler.stelekit.export.MarkdownExporter
import dev.stapler.stelekit.export.PlainTextExporter
import dev.stapler.stelekit.export.ShareProvider
import dev.stapler.stelekit.git.model.SyncState
import dev.stapler.stelekit.model.FilePath
import dev.stapler.stelekit.model.GraphId
import dev.stapler.stelekit.platform.AtomicFileWriter
import dev.stapler.stelekit.projectbridge.ClassicFileSideSetting
import dev.stapler.stelekit.projectbridge.ClassicGatedSidecarStore
import dev.stapler.stelekit.projectbridge.SyncedV2ProjectDiscovery
import dev.stapler.stelekit.projectbridge.WebFileSideVerdict
import dev.stapler.stelekit.projectbridge.FileProjectSidecarStore
import dev.stapler.stelekit.sketch.v2.runtime.session.ClassicNoticeLedger
import dev.stapler.stelekit.sketch.v2.runtime.session.ProjectAckStore
import dev.stapler.stelekit.sketch.v2.runtime.session.SheetLeaseRegistry
import dev.stapler.stelekit.sketch.v2.runtime.telemetry.QualitySignals
import dev.stapler.stelekit.projectbridge.LoaderPageSettleProbe
import dev.stapler.stelekit.projectbridge.ProjectSidecarStore
import dev.stapler.stelekit.projectbridge.SketchCopyHost
import dev.stapler.stelekit.projectbridge.ProjectBridgeDeps
import dev.stapler.stelekit.projectbridge.ProjectBridgeSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import dev.stapler.stelekit.projectbridge.LocalBindingTable
import dev.stapler.stelekit.projectbridge.readAttachedSvgSheets
import dev.stapler.stelekit.projectbridge.BoundPagesReader
import dev.stapler.stelekit.projectbridge.loadFusionSetup
import dev.stapler.stelekit.sketchimport.readPngTags
import dev.stapler.stelekit.projectbridge.readBoundSources
import dev.stapler.stelekit.projectbridge.readYamlSnapshot
import dev.stapler.stelekit.ui.sketch.hasConfiguredProject
import dev.stapler.stelekit.ui.state.BlockStateManager

/** Bundles [GraphContent]'s core ViewModel stack (Parameter Object pattern). */
internal class GraphContentViewModelStack(
    val blockStateManager: BlockStateManager,
    val exportService: ExportService,
    val shareProvider: ShareProvider,
    val viewModel: StelekitViewModel,
)

/**
 * Builds [BlockStateManager], [ExportService], the platform [ShareProvider], and
 * [StelekitViewModel] for the active graph. Breaks the circular dependency between
 * `blockStateManager` (needs the graph path from `viewModel`) and `viewModel` (needs
 * `blockStateManager`) with a captured var so `blockStateManager` is created first with a lazy
 * lambda that resolves `viewModel` after both are initialised. Also keeps the export service's
 * clipboard in sync when the Compose clipboard changes (e.g. after an activity recreation on
 * Android).
 */
@Composable
internal fun rememberGraphContentViewModelStack(
    deps: GraphContentDeps,
    effectiveFileSystem: dev.stapler.stelekit.platform.FileSystem,
    graphIoStack: GraphContentGraphIoStack,
    clipboardProvider: ClipboardProvider,
    graphLoadDeferred: () -> Boolean = { false },
): GraphContentViewModelStack {
    val repos = deps.repos

    // Break the circular dependency: blockStateManager needs the graph path from viewModel,
    // and viewModel needs blockStateManager. We use a captured var so blockStateManager is
    // created first with a lazy lambda that resolves viewModel after both are initialised.
    var viewModelRef: StelekitViewModel? = null

    val blockStateManager = rememberBlockStateManager(repos, graphIoStack) { viewModelRef }

    val exportService = remember(clipboardProvider, repos) {
        ExportService(
            exporters = listOf(MarkdownExporter(), PlainTextExporter(), HtmlExporter(), JsonExporter(), BulletListExporter()),
            clipboard = clipboardProvider,
            blockRepository = repos.blockRepository,
        )
    }

    // Platform-specific share provider (share sheet, file save, etc.)
    val shareProvider = rememberShareProvider()

    // ViewModel scope must NOT be rememberCoroutineScope() — that scope is cancelled when the
    // composable leaves the composition, which would cancel all ViewModel coroutines on pause.
    val viewModelScope = remember {
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
    }
    val onSectionsLoaded = remember(repos) {
        dev.stapler.stelekit.sections.platformSectionSyncCallback(repos.pageRepository)
    }
    val seed = ViewModelSeedInputs(blockStateManager, exportService, onSectionsLoaded, viewModelScope, graphLoadDeferred)

    val viewModel = rememberStelekitViewModel(deps, effectiveFileSystem, graphIoStack, seed) { viewModelRef = it }

    LaunchedEffect(clipboardProvider) {
        viewModel.setClipboardProvider(clipboardProvider)
    }

    return GraphContentViewModelStack(blockStateManager, exportService, shareProvider, viewModel)
}

@Composable
private fun rememberBlockStateManager(
    repos: dev.stapler.stelekit.repository.RepositorySet,
    graphIoStack: GraphContentGraphIoStack,
    viewModelRefProvider: () -> StelekitViewModel?,
): BlockStateManager {
    val graphLoader = graphIoStack.graphLoader
    val graphWriter = graphIoStack.graphWriter
    return remember(repos, graphLoader, graphWriter) {
        BlockStateManager(
            blockRepository = repos.blockRepository,
            graphLoader = graphLoader,
            graphWriter = graphWriter,
            pageRepository = repos.pageRepository,
            graphPathProvider = { viewModelRefProvider()?.currentNotesPath },
            histogramWriter = repos.histogramWriter,
            writeActor = repos.writeActor,
            invalidationSource = repos.writeActor?.blockInvalidations,
            pushSource = repos.writeActor?.blocksPushed,
        )
    }
}

/** Late-bound inputs to [rememberStelekitViewModel]'s construction (parameter-count relief). */
private class ViewModelSeedInputs(
    val blockStateManager: BlockStateManager,
    val exportService: ExportService,
    val onSectionsLoaded: (suspend (dev.stapler.stelekit.sections.SectionManifest, Map<String, dev.stapler.stelekit.sections.SectionState>) -> Unit)?,
    val viewModelScope: kotlinx.coroutines.CoroutineScope,
    val graphLoadDeferred: () -> Boolean,
)

@Composable
private fun rememberStelekitViewModel(
    deps: GraphContentDeps,
    effectiveFileSystem: dev.stapler.stelekit.platform.FileSystem,
    graphIoStack: GraphContentGraphIoStack,
    seed: ViewModelSeedInputs,
    onCreate: (StelekitViewModel) -> Unit,
): StelekitViewModel {
    val repos = deps.repos
    val graphManager = deps.graphManager

    return remember(
        effectiveFileSystem, repos, deps.platformSettings, graphIoStack.graphLoader, graphIoStack.graphWriter,
        seed.blockStateManager, seed.exportService, graphManager, seed.viewModelScope,
    ) {
        StelekitViewModel(
            buildViewModelDependencies(deps, effectiveFileSystem, graphIoStack, seed)
        ).also {
            onCreate(it)
            it.startAutoSave()
        }
    }
}

private fun buildViewModelDependencies(
    deps: GraphContentDeps,
    effectiveFileSystem: dev.stapler.stelekit.platform.FileSystem,
    graphIoStack: GraphContentGraphIoStack,
    seed: ViewModelSeedInputs,
): StelekitViewModelDependencies {
    val repos = deps.repos
    val graphManager = deps.graphManager
    return StelekitViewModelDependencies(
        fileSystem = effectiveFileSystem,
        pageRepository = repos.pageRepository,
        blockRepository = repos.blockRepository,
        searchRepository = repos.searchRepository,
        graphLoader = graphIoStack.graphLoader,
        graphWriter = graphIoStack.graphWriter,
        platformSettings = deps.platformSettings,
        journalService = repos.journalService,
        blockStateManager = seed.blockStateManager,
        writeActor = repos.writeActor,
        undoManager = repos.undoManager,
        exportService = seed.exportService,
        bugReportBuilder = repos.bugReportBuilder,
        debugFlagRepository = repos.debugFlagRepository,
        histogramWriter = repos.histogramWriter,
        ringBuffer = repos.ringBuffer,
        activeGitSyncService = graphManager.activeGitSyncService,
        jobTracker = deps.jobTracker,
        localChangesCountFlow = deps.webSyncDeps.localChangesCountFlow,
        activeGraphIdProvider = { graphManager.getActiveGraphId()?.value },
        graphLoadDeferred = seed.graphLoadDeferred,
        initialGraphPathProvider = {
            graphManager.getActiveGraphInfo()?.takeIf { !it.isDemo }?.effectiveNotesPath?.value
        },
        onDismissGitDetection = { graphId -> graphManager.setGitDetectionDismissed(GraphId(graphId), true) },
        onDismissBrowserOnlySyncBanner = { graphId ->
            graphManager.setBrowserOnlySyncBannerDismissed(GraphId(graphId), true)
        },
        onDismissContentMismatchBanner = { graphId ->
            graphManager.setContentMismatchBannerDismissed(GraphId(graphId), true)
        },
        onSectionsLoaded = seed.onSectionsLoaded,
        scope = seed.viewModelScope,
        projectBridge = buildProjectBridgeDeps(deps, effectiveFileSystem, graphIoStack),
    )
}

/**
 * Dormant until the `homeSketch` flag is on: the coordinator built from this reads the flag at trigger time.
 * [ProjectBridgeDeps.hasConfiguredProject] is true once the project list (Story 5.9a) has created a project.
 */
internal fun buildProjectBridgeDeps(
    deps: GraphContentDeps,
    effectiveFileSystem: dev.stapler.stelekit.platform.FileSystem,
    graphIoStack: GraphContentGraphIoStack,
): ProjectBridgeDeps {
    val graphManager = deps.graphManager
    val busyCounter = deps.platformIntegrations.gitSyncBusyCounter
    val loader = graphIoStack.graphLoader
    val isGitSyncBusy = {
        busyCounter?.isBusy?.value == true ||
            graphManager.activeGitSyncService.value?.syncState?.value.let {
                it is SyncState.Fetching || it is SyncState.Merging || it is SyncState.Pushing || it is SyncState.Committing
            }
    }
    // One store (and so one mutex) per graph path; symlink resolution is off here (no common canonicalize).
    var cachedStore: Pair<String, ProjectSidecarStore>? = null
    val bridgeSettings = ProjectBridgeSettings(deps.platformSettings)
    val sidecarStore = {
        graphManager.getActiveGraphInfo()?.takeIf { !it.isDemo }?.effectiveNotesPath?.value?.let { root ->
            cachedStore?.takeIf { it.first == root }?.second ?: ClassicGatedSidecarStore(
                FileProjectSidecarStore(
                    effectiveFileSystem, root, AtomicFileWriter(effectiveFileSystem, { it }, ".tmp"),
                    deps.platformIntegrations.sketchWriterLease, isGitSyncBusy,
                ),
                effectiveFileSystem.classicFileSideNeedsOptIn,
                bridgeSettings::webClassicFileSide,
            ).also { cachedStore = root to it }
        }
    }
    val bridge = ProjectBridgeDeps(
        routerProvider = deps.routerHolder::get,
        sketchRepositories = { deps.repos.sketchRepositories },
        sidecarStore = sidecarStore,
        writeActor = { deps.repos.writeActor },
        fileSystem = effectiveFileSystem,
        // GitSyncService keeps its busy counter private, so also read the published in-progress states.
        isGitSyncBusy = isGitSyncBusy,
        settings = bridgeSettings,
        jobTracker = deps.jobTracker,
        readyGraphIds = graphManager.readyGraph.map { it?.id?.value },
        hasConfiguredProject = { hasConfiguredProject(deps.repos.sketchRepositories) },
        boundSources = {
            readBoundSources(deps.repos.sketchRepositories, BoundPagesReader(deps.repos.pageRepository) { path ->
                effectiveFileSystem.invalidateShadow(path)
                effectiveFileSystem.readFileSuspend(path)
            }, LocalBindingTable(deps.platformSettings))
        },
        yamlSnapshot = { sidecarStore()?.let { readYamlSnapshot(deps.repos.sketchRepositories, it) } },
        attachedSheets = {
            readAttachedSvgSheets(
                deps.repos.sketchRepositories, effectiveFileSystem,
                graphManager.getActiveGraphInfo()?.takeIf { !it.isDemo }?.effectiveNotesPath,
            ) { op -> deps.repos.writeActor?.execute(op = op) ?: op() }
        },
        fusionSetup = { loadFusionSetup(deps.repos.sketchRepositories) },
        pngTags = { readPngTags(deps.repos.sketchRepositories) },
        sheetLeases = SheetLeaseRegistry(deps.platformIntegrations.sketchWriterLease),
        syncedV2Discovery = {
            val store = sidecarStore()
            val gated = effectiveFileSystem.classicFileSideNeedsOptIn &&
                bridgeSettings.webClassicFileSide() == ClassicFileSideSetting.Off &&
                store != null && WebFileSideVerdict.of(store.storageStatus()) == WebFileSideVerdict.Available
            if (gated && store != null) SyncedV2ProjectDiscovery(store) else null
        },
        sketchDurability = deps.platformIntegrations.sketchDurability,
        pageLifecycle = deps.platformIntegrations.pageLifecycle,
        acks = ProjectAckStore(deps.platformSettings) { graphManager.readyGraphId?.value },
        classicNotices = ClassicNoticeLedger(deps.platformSettings),
        quality = QualitySignals(deps.platformSettings),
        browserPersistence = deps.platformIntegrations.browserPersistence,
        sketchInput = deps.platformIntegrations.sketchInput,
        sketchCopy = SketchCopyHost(
            router = deps.routerHolder::get,
            store = sidecarStore,
            fileSystem = effectiveFileSystem,
            graphRoot = { graphManager.getActiveGraphInfo()?.takeIf { !it.isDemo }?.effectiveNotesPath?.value },
            registry = { graphManager.graphRegistry.value },
            switchTo = { graphManager.switchGraph(it) },
        ),
        pageSettleProbe = LoaderPageSettleProbe(
            isIndexOnlyStub = { page ->
                deps.repos.pageRepository.getPageByName(page.pageName).first().getOrNull()?.isContentLoaded == false
            },
            registryHash = { path -> loader.fileRegistry.getContentHash(FilePath(path)) },
            readDisk = { path ->
                effectiveFileSystem.invalidateShadow(path)
                effectiveFileSystem.readFileSuspend(path)
            },
        ),
    )
    // GraphManager keeps ONE removal slot: chain onto whatever a root already installed (the cleanup is idempotent).
    val previousHandler = graphManager.onGraphRemoved
    graphManager.onGraphRemoved = { id ->
        previousHandler(id)
        bridge.onGraphRemoved(id.value)
    }
    return bridge
}

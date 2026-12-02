// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.browser

import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import kotlinx.browser.document
import dev.stapler.stelekit.db.DriverFactory
import dev.stapler.stelekit.db.GraphLockedElsewhereException
import dev.stapler.stelekit.db.GraphManager
import dev.stapler.stelekit.db.writeLastNotesPath
import dev.stapler.stelekit.git.GitHostAdapter
import dev.stapler.stelekit.git.WasmGitRepository
import dev.stapler.stelekit.git.registerGitSync
import dev.stapler.stelekit.git.model.GitConfig
import dev.stapler.stelekit.git.model.GitHostConfig
import dev.stapler.stelekit.git.resolve
import dev.stapler.stelekit.platform.FileSystem
import dev.stapler.stelekit.platform.HostAccessState
import dev.stapler.stelekit.platform.HostDirectorySync
import dev.stapler.stelekit.platform.HostReconnectStage
import dev.stapler.stelekit.platform.EphemeralSettingsMode
import dev.stapler.stelekit.platform.PlatformFileSystem
import dev.stapler.stelekit.platform.PlatformSettings
import dev.stapler.stelekit.platform.security.CredentialStore
import dev.stapler.stelekit.sync.WasmSectionSyncService
import dev.stapler.stelekit.repository.GraphBackend
import dev.stapler.stelekit.model.DEMO_GRAPH_ID
import dev.stapler.stelekit.model.EffectiveNotesPath
import dev.stapler.stelekit.service.WasmMediaAttachmentService
import dev.stapler.stelekit.ui.StelekitApp
import dev.stapler.stelekit.ui.components.settings.ReconciliationUiState
import kotlinx.browser.localStorage
import kotlinx.browser.window
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

// Fixed stage names only: never pass graph identifiers, paths, credentials or exception text.
private fun markBootStage(stage: String): Unit = js(
    """
    (function() {
        try {
            window.__stelekit_boot_stage = stage;
            if (typeof window.__stelekit_set_boot_stage === 'function') {
                window.__stelekit_set_boot_stage(stage);
            }
        } catch (_) {}
    })()
    """
)

private fun showReconnectUnavailable(): Unit = js("window.alert('The saved folder for this graph is not ready. Reload to restore its saved link, then retry Reconnect folder. Your saved data is unchanged; no other folder was selected.')")
private fun markSteleKitReady(): Unit = js("window.__stelekit_ready = true")
private fun markGraphDialogCapable(capable: Boolean): Unit = js("window.__stelekit_native_graph_picker = capable")
private fun markDriverBackend(backend: String): Unit = js("window.__stelekit_driver_backend = backend")

// Story 5.1.3: `beforeunload` warning gated on PlatformFileSystem.dirtyFileCountFlow.
//
// The beforeunload callback is a plain JS event handler — it cannot suspend to read a Kotlin
// StateFlow directly — so [setShouldWarnMirror] keeps a JS-global boolean mirror current every
// time `dirtyFileCountFlow` emits (see the collector in main() below), computed via
// [shouldWarnOnUnload] so the exact same gating decision the unit test exercises is what actually
// runs in production. The listener installed by [registerBeforeUnloadWarning] reads that mirror
// synchronously when the event fires. This is the *only* place the dirty count is mirrored; the
// mirror is written from, and only from, `dirtyFileCountFlow`, so it cannot drift from the same
// flow Surface 1's badge already reads.

/**
 * Pure gating decision for the `beforeunload` warning (Task 5.1.3c). Kept as a standalone,
 * side-effect-free function so it is unambiguous and reviewable in isolation; `Main.kt` lives in
 * wasmJsMain and cannot be imported from `commonTest`, so `WasmGitWriteServiceAlgorithmsTest.kt`
 * re-verifies this exact one-line contract via a pure-Kotlin double, following the Epic 6.1
 * precedent for wasmJsMain-only orchestration logic.
 */
internal fun shouldWarnOnUnload(dirtyCount: Int): Boolean = dirtyCount > 0

private fun setShouldWarnMirror(shouldWarn: Boolean): Unit = js("window.__stelekit_should_warn = shouldWarn")

/**
 * web-credential-persistence (Task 1.4.1a): resolves a git HTTPS token from the real
 * [CredentialStore], falling back to the legacy [PlatformFileSystem.githubToken] plaintext value
 * during the transition window before [migrateLegacyGitCredential] has copied it over. `internal`
 * (not inlined in the `configResolver` lambda literal) so it has its own test seam — see
 * `MainCredentialWiringTest.kt`.
 */
internal fun resolveGitHttpsToken(httpsTokenKey: String?): String =
    httpsTokenKey?.let { CredentialStore().retrieve(it) } ?: PlatformFileSystem.githubToken ?: ""

/**
 * web-credential-persistence (Task 1.4.2a): one-time, boot-local migration of
 * [persistWebGitCredentials]'s legacy plaintext `githubToken` `PlatformSettings` value into the
 * real, encrypted [CredentialStore] — check-before-write on the target key makes this idempotent,
 * no separate "already migrated" flag needed. `internal` (not `private`) so it has its own test
 * seam — see `MainCredentialMigrationTest.kt`. Not called from [runEphemeralSession]: that path's
 * `PlatformSettings`/[CredentialStore] reads/writes already route through
 * [EphemeralSettingsMode]'s in-memory map, so there is no real legacy plaintext to migrate there.
 */
internal suspend fun migrateLegacyGitCredential(graphId: String) {
    val targetKey = "git_https_token_$graphId"
    if (CredentialStore().retrieve(targetKey) != null) return
    val legacy = PlatformSettings().getString("githubToken", "")
    if (legacy.isBlank()) return
    CredentialStore().store(targetKey, legacy)
    val settings = PlatformSettings()
    settings.putString("githubOwner", "")
    settings.putString("githubRepo", "")
    settings.putString("githubBranch", "")
    settings.putString("githubToken", "")
}

private fun registerBeforeUnloadWarning(): Unit = js(
    """
    (function() {
        window.addEventListener("beforeunload", function(event) {
            if (window.__stelekit_should_warn) {
                event.preventDefault();
                event.returnValue = "";
            }
        });
    })()
    """
)

// Browsers natively treat Tab/Shift+Tab as focus-traversal keys, moving focus off the Compose
// canvas before Compose's own key-event pipeline (e.g. BlockEditor's onPreviewKeyEvent) ever
// sees them — Shift+Tab in particular can jump focus backward to some other focusable element
// on the page, so outdent silently never fires. On desktop this doesn't happen because
// ComposePanel (AWT) disables focus-traversal keys on itself; Compose for Web installs no such
// override, so we must call preventDefault() ourselves. This listener runs on `window` in the
// capture phase — before Skiko's own canvas listener in the bubble phase — and only cancels the
// browser's default action; it does not stop propagation, so Compose still receives and handles
// the same keydown event normally. The `event.target` check (capture phase does not change
// `target`, only propagation order) scopes this to the Skiko canvas so Tab still behaves normally
// for any other focusable element on the page (e.g. browser chrome, future non-Compose widgets).
private fun preventBrowserTabFocusTraversal(): Unit = js(
    """
    (function() {
        window.addEventListener("keydown", function(event) {
            if (event.key === "Tab" && event.target && event.target.tagName === "CANVAS") {
                event.preventDefault();
            }
        }, true);
    })()
    """
)

internal suspend fun reconnectLinkedFolderAtBoot(
    sync: HostDirectorySync,
    graphId: String,
    timeoutMs: Long = 30_000,
    reportStage: (HostReconnectStage) -> Unit = { stage ->
        markBootStage(
            when (stage) {
                HostReconnectStage.SavedHandleLookup -> "host-saved-handle-lookup"
                HostReconnectStage.FolderPermissionCheck -> "host-folder-permission-check"
            },
        )
    },
): HostAccessState = withTimeout(timeoutMs) {
    sync.reconnectHostDirectory(graphId, reportStage)
}

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    markBootStage("main-entered")
    preventBrowserTabFocusTraversal()
    dev.stapler.stelekit.platform.WebCanvasDrop.host = dev.stapler.stelekit.platform.LazyCanvasFileDrop()
    val scope = MainScope()

    // One-shot startup sweep for an interrupted relocate's staging directory (Story 3.1.2), the
    // Web counterpart of MainActivity.kt's Android call — self-contained and unconditional
    // (no GraphManager/graph-registry lookup needed), so it runs as its own child launch rather
    // than being threaded through the boot sequence below. Fire-and-forget: never gates first
    // paint, matching this sweep's best-effort "matters on next launch, not this one" nature.
    scope.launch {
        dev.stapler.stelekit.db.sweepWasmJsRelocationStaging(scope)
    }

    scope.launch(CoroutineExceptionHandler { _, throwable ->
        println("[SteleKit] Fatal startup error: ${throwable.message}")
        showBootError()
    }) {
        // The "open temporarily" flow (Sidebar's GraphSwitcher → startEphemeralSession()) reloads
        // into this exact URL — a fresh page load is required because DriverFactory caches exactly
        // one SQLite driver for the lifetime of the page (see createEphemeralDriverAsync's KDoc),
        // so an in-place mode switch isn't possible once the normal boot path below has already
        // created a persistent one. This is a genuinely separate boot sequence, not a variant of
        // the normal one below — it skips OPFS, localStorage/PlatformSettings, and host-directory
        // sync entirely rather than threading an "ephemeral" flag through that whole sequence.
        if (window.location.search.contains("mode=ephemeral")) {
            runEphemeralSession(scope)
            return@launch
        }

        // Allow E2E tests to open a named OPFS graph via localStorage override.
        // Tests set window.localStorage['__stelekit_test_graph'] = 'name' before loading.
        val graphId = localStorage.getItem("__stelekit_test_graph") ?: "default"
        val opfsGraphPath = "/stelekit/$graphId"

        val opfsFileSystem = PlatformFileSystem()

        // Once per page load (Task 1.4.7m, D-137): the verdict the storage status waits for; never gates first paint.
        dev.stapler.stelekit.platform.PageLoadProbe(
            probe = { dev.stapler.stelekit.platform.OpfsCapability().probe() },
            record = opfsFileSystem::recordProbe,
        ).startOnce(scope)

        // Wire GitHub config before preload() so the lazy GitHub-fetch fallback in
        // PlatformFileSystem.readFileSuspend() has credentials available for returning
        // users whose OPFS cache may already contain stale entries.
        val ghSettings = PlatformSettings()
        val ghOwner = ghSettings.getString("githubOwner", "")
        val ghRepo = ghSettings.getString("githubRepo", "")
        val ghBranch = ghSettings.getString("githubBranch", "main")
        val ghToken = ghSettings.getString("githubToken", "").ifEmpty { null }
        PlatformFileSystem.githubOwner = ghOwner
        PlatformFileSystem.githubRepo = ghRepo
        PlatformFileSystem.githubBranch = ghBranch
        PlatformFileSystem.githubToken = ghToken
        WasmSectionSyncService.githubOwner = ghOwner
        WasmSectionSyncService.githubRepo = ghRepo
        WasmSectionSyncService.githubBranch = ghBranch
        WasmSectionSyncService.githubToken = ghToken
        WasmSectionSyncService.graphId = graphId

        // web-credential-persistence (Task 1.2.2a): must be a direct, awaited suspend call on the
        // boot coroutine, never a detached scope.launch{} — configResolver and migration below
        // both need the decrypted cache warm before they run (pre-mortem P1).
        markBootStage("credentials-loading")
        CredentialStore.preload()
        markBootStage("credentials-ready")
        markBootStage("credential-migration")
        migrateLegacyGitCredential(graphId)
        markBootStage("credential-migrated")

        // Story 4.3.1: shared configResolver for the write engine (WasmGitRepository), built from
        // the same PlatformFileSystem.githubOwner/githubRepo/githubToken companion fields the read
        // path (readFileSuspend() above, WasmSectionSyncService) already trusts — one credential
        // source for both read and write, per GitHostAdapter's shared-adapter design (Epic 1.1).
        // GitConfig itself carries no raw remote URL (see GitConfigRepository's KDoc), so the URL is
        // synthesized from owner/repo; null when no GitHub repo is configured yet (git sync unset up).
        val configResolver: suspend (GitConfig) -> GitHostConfig? = resolver@{ config ->
            val owner = PlatformFileSystem.githubOwner
            val repo = PlatformFileSystem.githubRepo
            if (owner.isEmpty() || repo.isEmpty()) return@resolver null
            val remoteUrl = "https://github.com/$owner/$repo"
            GitHostAdapter.resolve(config, remoteUrl, resolveGitHttpsToken(config.httpsTokenKey))
        }
        val wasmGitRepository = WasmGitRepository.withDefaultClient(opfsFileSystem, configResolver)

        // Story 5.1.3: warn before closing/navigating away while there are unsynced changes.
        // Registered once at startup; gated at fire-time on a JS-mirrored copy of
        // shouldWarnOnUnload(dirtyFileCountFlow.value) (see setShouldWarnMirror's comment above)
        // kept current by this collector for the lifetime of the page — same flow Surface 1's
        // badge already reads, no second "hasUnsavedChanges"-shaped field.
        registerBeforeUnloadWarning()
        scope.launch {
            opfsFileSystem.dirtyFileCountFlow.collect { count -> setShouldWarnMirror(shouldWarnOnUnload(count)) }
        }

        // preload() must run after GitHub config is wired; directoryExists() requires preload().
        markBootStage("filesystem-loading")
        opfsFileSystem.preload(opfsGraphPath)
        markBootStage("filesystem-ready")

        // Epic 2.2 (Task 2.2.1c): silently resume a previously-connected host directory, if any —
        // its own sequential startup step, matching this function's existing "config wiring →
        // preload → driver → ..." step ordering. A no-op (resolves to NotApplicable) for the vast
        // majority of users who have never connected a host directory.
        markBootStage("host-reconnecting")
        val hostAccessState = try {
            reconnectLinkedFolderAtBoot(opfsFileSystem.hostDirectorySync, graphId)
        } catch (e: TimeoutCancellationException) {
            // Timeouts are cancellation, so the startup CoroutineExceptionHandler will not render them.
            showBootError()
            return@launch
        }
        if (hostAccessState == HostAccessState.PromptNeeded || hostAccessState == HostAccessState.Denied) {
            awaitLinkedFolderRecovery(opfsFileSystem.hostDirectorySync)
        }
        markBootStage("host-reconnected")
        // Diagnostic: opfsGraphPath printed alongside hostGraphOpfsPath (logged by
        // HostDirectorySync.setHostAccessState) so a persisted-envelope mismatch between the two is
        // directly visible in the console instead of only inferred from a later silent-defer warning.
        println(
            "[SteleKit] reconnectHostDirectory('$graphId'): ${opfsFileSystem.hostDirectorySync.hostAccessStateFlow.value} " +
                "(opfsGraphPath=$opfsGraphPath, hostGraphOpfsPath=${opfsFileSystem.hostDirectorySync.hostGraphOpfsPath})",
        )

        val isNewUser = !opfsFileSystem.directoryExists(opfsGraphPath)

        val driverFactory = DriverFactory()
        val backend = try {
            markBootStage("database-opening")
            driverFactory.createDriverAsync(graphId)
            markBootStage("database-ready")
            markDriverBackend("opfs")
            GraphBackend.SQLDELIGHT
        } catch (e: GraphLockedElsewhereException) {
            println("[SteleKit] ${e.message}")
            showBootRefusal(driverLockName(graphId))
            return@launch
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            println("[SteleKit] SQLite driver init failed: ${e.message}")
            showBootError()
            return@launch
        }

        val fileSystem: FileSystem = opfsFileSystem
        val graphPath = opfsGraphPath
        // Preserve the registry on startup failure; only successful persistent boots reach here.
        if (!isNewUser) {
            PlatformSettings().writeLastNotesPath(EffectiveNotesPath(graphPath))
        }

        val graphManager = GraphManager(
            platformSettings = PlatformSettings(),
            driverFactory = driverFactory,
            fileSystem = fileSystem,
            defaultBackend = backend,
        )

        // Always register the demo graph; new users start on it.
        graphManager.addDemoGraph()
        if (isNewUser) {
            graphManager.switchGraph(DEMO_GRAPH_ID)
        }

        // Keep the file-system target in sync with graph switches; the demo is never OPFS-backed.
        scope.launch {
            graphManager.graphRegistry.collect { registry ->
                val activeId = registry.activeGraphId ?: return@collect
                if (activeId == DEMO_GRAPH_ID) return@collect
                val info = registry.graphs.firstOrNull { it.id == activeId } ?: return@collect
                @OptIn(dev.stapler.stelekit.model.RegistryRootPath::class) val opfsGraphKey = info.path // OPFS keys graphs by registry path
                opfsFileSystem.switchActiveGraph(opfsGraphKey)
            }
        }

        markSteleKitReady()
        markGraphDialogCapable(dev.stapler.stelekit.platform.showDirectoryPickerSupported())

        markBootStage("compose-mounting")
        ComposeViewport(document.body!!) {
            SideEffect { markBootStage("compose-mounted") }
            val wasmAttachmentService = remember { WasmMediaAttachmentService(fileSystem) }
            // Pull-only copy ("Copy pages from..."): in-memory staging, nothing to resume across reloads.
            val copyHost = remember {
                dev.stapler.stelekit.ui.screens.copy.inMemoryCopyHostConfig(dev.stapler.stelekit.merge.SourcePlatform.Web)
            }
            WebTableEnvironment {
            StelekitApp(
                fileSystem = fileSystem,
                graphPath = graphPath,
                deps = dev.stapler.stelekit.ui.StelekitAppDeps(
                    graphManager = graphManager,
                    captureDeps = dev.stapler.stelekit.ui.StelekitAppCaptureDeps(copyHost = copyHost),
                    lifecycleHooks = dev.stapler.stelekit.ui.StelekitAppLifecycleHooks(
                        // WasmMediaAttachmentService.attachBytes (drag-and-drop) needs a
                        // NotificationManager to surface a failure toast, but StelekitApp creates
                        // that instance after deps is built — attach it once ready, mirroring
                        // CaptureController.attachNotificationManager's same pattern on Desktop.
                        onNotificationManagerReady = { nm -> wasmAttachmentService.attachNotificationManager(nm) },
                    ),
                    platformIntegrations = dev.stapler.stelekit.ui.StelekitAppPlatformIntegrations(
                        backgroundSyncSchedulerFactory = dev.stapler.stelekit.git.BackgroundSyncSchedulerFactory.None,
                        backgroundTaskScheduler = dev.stapler.stelekit.jobs.schedule.NoopTaskScheduler(),
                        taskRegistry = dev.stapler.stelekit.jobs.schedule.TaskRegistry().also { it.registerGitSync() },
                        sketchWriterLease = dev.stapler.stelekit.platform.WasmSketchWriterLease(
                            readyGraphId = dev.stapler.stelekit.platform.readyGraphIdState(graphManager),
                            reloadSidecarRoot = opfsFileSystem::reloadSidecarRoot,
                        ),
                        browserPersistence = dev.stapler.stelekit.platform.WasmBrowserPersistence(),
                        sketchInput = dev.stapler.stelekit.platform.WebSketchPlatformInput.sketchInput(document.body!!),
                        sketchDurability = dev.stapler.stelekit.projectbridge.FileSystemSketchDurability(fileSystem, graphRoot = { graphPath }),
                        pageLifecycle = dev.stapler.stelekit.platform.WasmPageLifecycle(),
                        platformCaps = dev.stapler.stelekit.asset.pipeline.PlatformCaps.NONE,
                        attachmentService = wasmAttachmentService,
                        gitRepository = wasmGitRepository,
                        graphMoveQuiesceStrategy =
                            dev.stapler.stelekit.db.createWasmJsGraphMoveQuiesceStrategy(opfsFileSystem),
                        hostLinkStep =
                            dev.stapler.stelekit.db.createWasmJsHostLinkStep(opfsFileSystem.hostDirectorySync),
                        storageLocationResolver =
                            dev.stapler.stelekit.db.createWasmJsStorageLocationResolver(
                                graphManager = graphManager,
                                hostAccessState = { opfsFileSystem.hostAccessStateFlow.value },
                            ),
                        insufficientSpaceCheck =
                            dev.stapler.stelekit.db.WasmJsInsufficientSpaceCheck(),
                    ),
                    webSyncDeps = dev.stapler.stelekit.ui.StelekitAppWebSyncDeps(
                        localChangesCountFlow = opfsFileSystem.dirtyFileCountFlow,
                        hostAccessStateFlow = opfsFileSystem.hostAccessStateFlow,
                        hostWritePendingCountFlow = opfsFileSystem.hostWritePendingCountFlow,
                        hostWriteStuckFlow = opfsFileSystem.hostDirectorySync.hostWriteStuckFlow,
                        // Bug fix: read the CURRENT active graph via opfsFileSystem.currentGraphId()/
                        // graphRootPath() at click time, not the boot-time graphId/opfsGraphPath locals
                        // — graphManager.graphRegistry's collector (below) can have switched opfsFileSystem
                        // to a different graph since page load, and these callbacks must act on whichever
                        // graph the user is actually looking at when they click.
                        onReconnectHostDirectory = {
                            val sync = opfsFileSystem.hostDirectorySync
                            val request = sync.beginHostDirectoryAccessRequest(opfsFileSystem.currentGraphId())
                            if (request == null) {
                                showReconnectUnavailable()
                            } else {
                                scope.launch { sync.completeHostDirectoryAccessRequest(request) }
                            }
                        },
                        // Task 3.1.1c: "Enable live folder sync" — wired the same way the badge's flows
                        // above are, straight to HostDirectorySync.connectHostDirectory. Its own internal
                        // showDirectoryPicker → runHostReconciliation sequence already leaves hostDirHandle
                        // unset on any failure, so a non-Granted result here always means "nothing changed."
                        // lastReconciliationSummary is stashed by runHostReconciliation on the same call,
                        // so it is always fresh when result == Granted.
                        onConnectHostDirectory = connectHostDirectory@{
                            val result = opfsFileSystem.hostDirectorySync.connectHostDirectory(opfsFileSystem.graphRootPath())
                            val summary = opfsFileSystem.hostDirectorySync.lastReconciliationSummary
                            if (result != HostAccessState.Granted || summary == null) {
                                return@connectHostDirectory ReconciliationUiState.Failed(
                                    "Couldn't finish comparing your files"
                                )
                            }
                            ReconciliationUiState.Summary(
                                identical = summary.identical,
                                hostChangedConflict = summary.hostChangedConflict,
                                hostOnlyNew = summary.hostOnlyNew,
                                browserOnlyNeedsPush = summary.browserOnlyNeedsPush,
                            )
                        },
                        // Task 4.1.2c: detaches the current graph's folder and persists the
                        // resulting AppOwned storage_locations row in one step (see
                        // unlinkHostDirectoryAndPersist's own doc comment). A Left is rethrown as
                        // a Throwable so FolderSyncSettings's own onUnlink catch block logs it —
                        // that lambda's declared suspend () -> Unit shape has nowhere else to
                        // surface an Either failure.
                        onUnlinkHostDirectory = unlink@{
                            val result = dev.stapler.stelekit.db.unlinkHostDirectoryAndPersist(
                                opfsFileSystem.hostDirectorySync,
                                opfsFileSystem.currentGraphId(),
                                onGraphLocationDetermined = graphManager::onGraphLocationDetermined,
                            )
                            if (result is arrow.core.Either.Left) {
                                throw RuntimeException(result.value.message)
                            }
                        },
                    ),
                ),
            )
            }
        }
    }
}

/**
 * The "open temporarily" boot sequence: a graph that lives entirely in memory for the lifetime of
 * this tab. [EphemeralSettingsMode.enable] is called first, before anything else touches
 * [PlatformSettings] — `persistWebGitCredentials`/`GitCredentialConnectionStore` (reached if the
 * user configures git sync this session) both instantiate `PlatformSettings()` directly with no
 * injection seam, so this flag is what keeps a temporary session's credentials out of permanent
 * `localStorage` rather than requiring every credential-persistence call site to know about
 * ephemeral mode individually.
 *
 * Deliberately does not reuse the normal boot path's returning-user/demo-fallback/host-directory
 * logic above — none of it applies to a graph that starts empty every time and is never persisted:
 * there is no OPFS content to preload, no `lastNotesPath` to migrate, and connecting a host
 * directory would reintroduce exactly the persistent side channel this mode exists to avoid.
 */
@OptIn(ExperimentalComposeUiApi::class)
private suspend fun runEphemeralSession(scope: CoroutineScope) {
    EphemeralSettingsMode.enable()
    // Direct, awaited suspend call — same boot-ordering requirement as the normal path above.
    // Not a real persistence step here (EphemeralSettingsMode.active is already true), just a
    // fresh in-memory-only key so store()/retrieve() behave consistently for this session.
    markBootStage("credentials-loading")
    CredentialStore.preload()
    markBootStage("credentials-ready")

    val fileSystem = PlatformFileSystem()
    fileSystem.markEphemeral()
    dev.stapler.stelekit.platform.PageLoadProbe(
        probe = { dev.stapler.stelekit.platform.OpfsCapability().probe() },
        record = fileSystem::recordProbe,
    ).startOnce(scope)
    val graphPath = "/stelekit/ephemeral"
    markBootStage("filesystem-loading")
    fileSystem.preload(graphPath)
    markBootStage("filesystem-ready")

    val configResolver: suspend (GitConfig) -> GitHostConfig? = resolver@{ config ->
        val owner = PlatformFileSystem.githubOwner
        val repo = PlatformFileSystem.githubRepo
        if (owner.isEmpty() || repo.isEmpty()) return@resolver null
        val remoteUrl = "https://github.com/$owner/$repo"
        GitHostAdapter.resolve(config, remoteUrl, resolveGitHttpsToken(config.httpsTokenKey))
    }
    val wasmGitRepository = WasmGitRepository.withDefaultClient(fileSystem, configResolver)

    val driverFactory = DriverFactory()
    markBootStage("database-opening")
    driverFactory.createEphemeralDriverAsync()
    markBootStage("database-ready")
    markDriverBackend("memory-ephemeral")

    // platformSettings is now backed by EphemeralSettingsMode's in-memory map (enabled above),
    // so the graph registry this constructs/persists internally never reaches localStorage either.
    val graphManager = GraphManager(
        platformSettings = PlatformSettings(),
        driverFactory = driverFactory,
        fileSystem = fileSystem,
        defaultBackend = GraphBackend.SQLDELIGHT,
    )
    val ephemeralGraphId = graphManager.addGraph(graphPath)
    graphManager.switchGraph(ephemeralGraphId)

    markSteleKitReady()
    markGraphDialogCapable(false)

    markBootStage("compose-mounting")
    ComposeViewport(document.body!!) {
        SideEffect { markBootStage("compose-mounted") }
        WebTableEnvironment {
        StelekitApp(
            fileSystem = fileSystem,
            graphPath = graphPath,
            deps = dev.stapler.stelekit.ui.StelekitAppDeps(
                graphManager = graphManager,
                platformIntegrations = dev.stapler.stelekit.ui.StelekitAppPlatformIntegrations(
                    backgroundSyncSchedulerFactory = dev.stapler.stelekit.git.BackgroundSyncSchedulerFactory.None,
                    backgroundTaskScheduler = dev.stapler.stelekit.jobs.schedule.NoopTaskScheduler(),
                    taskRegistry = dev.stapler.stelekit.jobs.schedule.TaskRegistry().also { it.registerGitSync() },
                    sketchWriterLease = dev.stapler.stelekit.platform.WasmSketchWriterLease(
                        readyGraphId = dev.stapler.stelekit.platform.readyGraphIdState(graphManager),
                        reloadSidecarRoot = fileSystem::reloadSidecarRoot,
                    ),
                    browserPersistence = dev.stapler.stelekit.platform.WasmBrowserPersistence(),
                    sketchInput = dev.stapler.stelekit.platform.WebSketchPlatformInput.sketchInput(document.body!!),
                    sketchDurability = dev.stapler.stelekit.projectbridge.FileSystemSketchDurability(fileSystem, graphRoot = { graphPath }),
                    pageLifecycle = dev.stapler.stelekit.platform.WasmPageLifecycle(),
                    platformCaps = dev.stapler.stelekit.asset.pipeline.PlatformCaps.NONE,
                    attachmentService = WasmMediaAttachmentService(fileSystem),
                    gitRepository = wasmGitRepository,
                    // graphMoveQuiesceStrategy/storageLocationResolver intentionally left null — an
                    // ephemeral session has no persistent storage to relocate to/from (see this
                    // function's own doc), so "Move storage location…" stays inert here.
                ),
                webSyncDeps = dev.stapler.stelekit.ui.StelekitAppWebSyncDeps(
                    localChangesCountFlow = fileSystem.dirtyFileCountFlow,
                    hostAccessStateFlow = fileSystem.hostAccessStateFlow,
                    hostWritePendingCountFlow = fileSystem.hostWritePendingCountFlow,
                    hostWriteStuckFlow = fileSystem.hostDirectorySync.hostWriteStuckFlow,
                    onReconnectHostDirectory = {},
                    onConnectHostDirectory = {
                        ReconciliationUiState.Failed("Connecting a local folder isn't available in a temporary session")
                    },
                ),
            ),
        )
        }
    }
}

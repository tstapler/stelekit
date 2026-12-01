package dev.stapler.stelekit.platform

import arrow.core.Either
import arrow.core.right
import dev.stapler.stelekit.coroutines.GraphScopedSession
import dev.stapler.stelekit.error.DomainError
import dev.stapler.stelekit.git.model.DirtyEntry
import dev.stapler.stelekit.git.model.DirtyOp
import dev.stapler.stelekit.git.model.DirtySetMarker
import dev.stapler.stelekit.git.model.PendingCommit
import dev.stapler.stelekit.git.model.gitApiJson
import dev.stapler.stelekit.sketch.v2.scene.SceneLimits
import dev.stapler.stelekit.sync.WasmSectionSyncService
import dev.stapler.stelekit.util.UuidGenerator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.await
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.time.Clock

actual class PlatformFileSystem actual constructor() : FileSystem {
    private val homeDir = "/stelekit"
    private val cache = mutableMapOf<String, String>()
    private val bytesCache = mutableMapOf<String, ByteArray>()

    /** Non-live files of the sidecar root (D-143): listed by name, never read into memory by the preload. */
    private val sidecarNamesOnly = mutableSetOf<String>()

    /** How the last sidecar-root byte preload ended; [preloadState] is derived from it (Task 1.4.7j, D-124). */
    internal var sidecarPreloadOutcome: SidecarPreloadOutcome = SidecarPreloadOutcome.Loaded(0L)
        private set

    // Task 1.4.7j (D-124, D-128, D-131): the availability facts the storage status is reduced from.
    /** Time source of the status clock; a test replaces it. */
    internal var nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() }

    /** The cap on the summed size of the live sidecar files (D-131); a test lowers it instead of writing 128 MB. */
    internal var maxPreloadBytes: Long = SceneLimits.Default.maxPreloadBytes
    private var checkStartedMs: Long = nowMs()
    private var probe: OpfsProbeResult? = null
    private val _preloadState = MutableStateFlow<PreloadState>(PreloadState.NotStarted)
    private val _storageStatus = MutableStateFlow<V2StorageStatus>(V2StorageStatus.Checking)
    private var sweepJob: Job? = null

    /** The state of the sidecar-root byte preload; the text preload of the other pages never holds it. */
    val preloadState: StateFlow<PreloadState> = _preloadState.asStateFlow()

    /** [storageStatus] as a flow, refreshed on every fact and at the 10 s and 60 s marks of the reducer. */
    val storageStatusFlow: StateFlow<V2StorageStatus> = _storageStatus.asStateFlow()

    /** Records the startup OPFS probe (Task 1.4.7m starts it once per page load); until then the verdict is `NotProbed`. */
    fun recordProbe(result: OpfsProbeResult) {
        probe = result
        refreshStorageStatus()
    }

    private fun elapsedMs(): Long = nowMs() - checkStartedMs

    private fun computeStorageStatus(): V2StorageStatus = V2StorageStatusReducer.reduce(
        verdict = probe?.verdict ?: OpfsStorageVerdict.NotProbed,
        preload = _preloadState.value,
        elapsedMs = elapsedMs(),
        sessionOnly = ephemeral,
        privateSuspected = probe?.privateSuspected == true && !ephemeral,
    )

    private fun refreshStorageStatus() {
        _storageStatus.value = computeStorageStatus()
    }

    private fun startCheck() {
        checkStartedMs = nowMs()
        _preloadState.value = PreloadState.Loading
        refreshStorageStatus()
        scope.launch {
            delay(V2StorageStatusReducer.CHECK_TIMEOUT_MS)
            refreshStorageStatus()
            delay(V2StorageStatusReducer.LATE_OK_RECOVERY_MS)
            refreshStorageStatus()
        }
    }

    /** Ends the sidecar-root preload with [outcome]: it is kept, and [preloadState] and the status follow it. */
    private fun finishSidecarPreload(outcome: SidecarPreloadOutcome) {
        sidecarPreloadOutcome = outcome
        val at = elapsedMs()
        _preloadState.value = when (outcome) {
            is SidecarPreloadOutcome.Loaded -> PreloadState.Ok(at)
            is SidecarPreloadOutcome.TooLarge -> PreloadState.Failed(StorageReason.PreloadTooLarge, at)
            is SidecarPreloadOutcome.Failed -> PreloadState.Failed(StorageReason.PreloadFailed, at)
        }
        refreshStorageStatus()
    }
    private val blobUrlCache = mutableMapOf<String, String>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * The "open temporarily" flow's storage mode: [cache]/[bytesCache]/[dirtySet] behave exactly
     * as in persistent mode (checked out files can be read, edited, and pushed via git normally
     * for the rest of this session), but nothing is ever mirrored to OPFS — no directory preload
     * on [preload], no `.stele-dirty-set.json` checkpoint, no per-write OPFS persistence. Closing
     * or reloading the tab discards everything. Set once via [markEphemeral] immediately after
     * construction, before [preload] — this can't be a constructor parameter without breaking the
     * `expect class PlatformFileSystem()` no-arg contract shared with JVM/Android/iOS.
     */
    private var ephemeral = false

    /** Must be called immediately after construction, before [preload] — see [ephemeral]'s doc. */
    fun markEphemeral() {
        ephemeral = true
    }

    // ── Epic 2.1/2.2: dirty-file tracking + .stele-dirty-set.json checkpoint ──────────────────
    // Epic 2.1 (web-host-sync-session-lifecycle): the dirty set/baseSha/pendingCommit/marker-write
    // scheduling fields, and hostDirectorySync itself, all now live on the per-graph
    // GraphSyncSession bundle held by sessionHolder below — see that class's KDoc — swapped
    // wholesale on every graph switch instead of being reset field-by-field in place.
    private val _dirtyFileCountFlow = MutableStateFlow(0)
    val dirtyFileCountFlow: StateFlow<Int> = _dirtyFileCountFlow.asStateFlow()

    // ── Epic 1.7 (Story 1.7.1): per-path in-flight OPFS-write tracking ────────────────────────
    // Populated when writeFile/writeFileBytes launches its OPFS-persisting write, self-cleans on
    // completion (success or failure). HostDirectorySync.scheduleHostWriteThrough (Phase 4) will
    // await a path's entry here before enqueueing it for host write-through, closing the crash
    // window where a host push could otherwise race ahead of the edit actually landing in OPFS.
    //
    // Story 1.4.7 (Task 1.4.7f, D-120): every OPFS operation goes through ONE ordered queue per path set; a path's tail
    // is what [opfsWriteDeferredFor] returns, so the host write-through also waits for every earlier operation.
    private val writeQueue = OpfsWriteQueue(scope) { pending -> jsSetUnpersistedWrites(pending) }

    /**
     * Task 1.7.1a: accessor for [path]'s currently in-flight OPFS-persisting write, if any.
     * Tested directly (Story 1.7.3) as well as exposed to [hostDirectorySync] via
     * [HostDirectorySync.CacheAccess.opfsWriteDeferredFor].
     */
    fun opfsWriteDeferredFor(path: String): Deferred<Unit>? = writeQueue.tailOf(path)

    private fun queueTextWrite(path: String, content: String) {
        writeQueue.enqueue(listOf(path)) {
            opfsWriteFile(path, content)
            Unit.right()
        }
    }

    private fun queueBytesWrite(path: String, data: ByteArray) {
        writeQueue.enqueue(listOf(path)) { persistBytes(path, data) }
    }

    private fun queueDelete(path: String) {
        writeQueue.enqueue(listOf(path)) {
            opfsDeleteFile(path)
            Unit.right()
        }
    }

    /** `opfsWriteFileBytes` throws on failure; a quota rejection becomes the typed `StorageQuotaExceeded`. */
    private suspend fun persistBytes(path: String, data: ByteArray): Either<DomainError, Unit> = try {
        opfsWriteFileBytes(path, data.toJsArrayBuffer())
        Unit.right()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        val message = e.message.orEmpty()
        OpfsErrors.write(path, if (message.contains(OpfsErrors.QUOTA_EXCEEDED_NAME)) OpfsErrors.QUOTA_EXCEEDED_NAME else message.ifEmpty { "write failed" })
    }

    /** `move()` first; the verified copy only when the move failed for a reason other than quota (a missing `move()`). */
    private suspend fun moveOrCopyVerify(from: String, to: String): Either<DomainError, Unit> {
        val moved = opfsMoveFile(from, to)
        return if (moved.isRight() || moved.leftOrNull() is DomainError.FileSystemError.StorageQuotaExceeded) moved else opfsCopyVerify(from, to)
    }

    // ── Epic 1.6: HostDirectorySync composition (architecture-review.md Blocker 1 remediation) ─
    // Every Phase 2-7 host-directory-sync field/method lives on hostDirectorySync, never here.
    // Exposed non-privately so Main.kt/UI code can call its non-FileSystem-interface entry points
    // (reconnectHostDirectory, requestHostDirectoryAccess, connectHostDirectory, its StateFlows)
    // directly, without PlatformFileSystem needing to re-expose every one as a passthrough.
    //
    // Epic 1.1 (Task 1.1.2b): promoted from an anonymous object built inline at the
    // HostDirectorySync(...) call site to a private field, constructed once and reused across
    // every HostDirectorySync reconstruction below (switchActiveGraph). Deliberately a private
    // field rather than `PlatformFileSystem : HostDirectorySync.CacheAccess` — see ADR-019's
    // Alternatives Considered ("PlatformFileSystem : HostDirectorySync.CacheAccess") for why a
    // field keeps this dependency's direction correct without widening PlatformFileSystem's own
    // public surface for an abstraction only HostDirectorySync needs.
    private val cacheAccess: HostDirectorySync.CacheAccess = object : HostDirectorySync.CacheAccess {
        override fun get(path: String) = cache[path]
        override fun set(path: String, content: String) {
            cache[path] = content
        }
        override fun remove(path: String) {
            cache.remove(path)
        }
        override fun getBytes(path: String) = bytesCache[path]
        override fun setBytes(path: String, data: ByteArray) {
            bytesCache[path] = data
        }
        override fun removeBytes(path: String) {
            bytesCache.remove(path)
        }
        override fun keysUnder(opfsPath: String) =
            (cache.keys + bytesCache.keys).filter { it.startsWith("$opfsPath/") }.toSet()
        override fun writeOpfsMirror(path: String, content: String) {
            queueTextWrite(path, content)
        }
        override fun writeOpfsMirrorBytes(path: String, data: ByteArray) {
            queueBytesWrite(path, data)
        }
        override fun opfsWriteDeferredFor(path: String): Deferred<Unit>? = writeQueue.tailOf(path)
    }

    // ── Epic 2.1 (web-host-sync-session-lifecycle): per-graph session, swapped wholesale ──────
    // Replaces the old `var hostDirectorySync` field + hand-rolled `close()`-then-reconstruct
    // sequencing in `switchActiveGraph` — see GraphScopedSession's KDoc for the sequencing
    // guarantee this now delegates to (mirrors GraphManager.switchGraph()).
    private val sessionHolder = GraphScopedSession<OpfsGraphSlug, GraphSyncSession>()

    /**
     * One-line proxy onto the active session's [HostDirectorySync] — kept as a computed property
     * (not a stored field) so every existing call site (`Main.kt`, this class's own methods) reads
     * through [sessionHolder] without needing its own rewrite. Throws if read before [preload]'s
     * first [sessionHolder]`.switchTo` call completes — matches this class's other "no graph
     * loaded yet" call sites' fail-fast convention (see `GraphWriter.currentEpoch`).
     */
    internal val hostDirectorySync: HostDirectorySync get() = sessionHolder.current.hostDirectorySync

    // ── Epic 2.2 (Story 2.2.1/2.2.2): stable, PlatformFileSystem-owned callback/flow surface ──
    // Seeded once, never re-seeded on a graph switch — a fresh HostDirectorySync per graph would
    // otherwise reset a UI-bound StateFlow's identity (and its current value) out from under any
    // composable already collecting the old instance's flow. buildGraphSyncSession re-supplies
    // these into every freshly constructed HostDirectorySync via its Callbacks bundle instead.
    private val _hostAccessStateFlow = MutableStateFlow<HostAccessState>(HostAccessState.NotApplicable)
    val hostAccessStateFlow: StateFlow<HostAccessState> = _hostAccessStateFlow.asStateFlow()
    private val _hostWritePendingCountFlow = MutableStateFlow(0)
    val hostWritePendingCountFlow: StateFlow<Int> = _hostWritePendingCountFlow.asStateFlow()

    private var onHostConflictCallback: ((path: GraphRootedPath, hostContent: String) -> Unit)? = null
    private var onHostBytesConflictCallback: ((path: GraphRootedPath, hostBytes: ByteArray) -> Unit)? = null
    private var onHostWriteFailedCallback: ((error: DomainError.FileSystemError.WriteFailed) -> Unit)? = null

    /** Factory passed to every [sessionHolder]`.switchTo` call — see [GraphSyncSession]'s KDoc. */
    private fun buildGraphSyncSession(graphId: OpfsGraphSlug, sessionScope: CoroutineScope): GraphSyncSession {
        val sync = HostDirectorySync(
            graphId = graphId,
            cacheAccess = cacheAccess,
            callbacks = HostDirectorySync.Callbacks(
                onAccessStateChanged = { state -> _hostAccessStateFlow.value = state },
                onPendingCountChanged = { count -> _hostWritePendingCountFlow.value = count },
                onHostConflict = onHostConflictCallback,
                onHostBytesConflict = onHostBytesConflictCallback,
                onHostWriteFailed = onHostWriteFailedCallback,
            ),
        )
        return GraphSyncSession(
            graphId = graphId,
            scope = sessionScope,
            hostDirectorySync = sync,
            gitWriteState = GitWriteState(
                dirtySet = mutableMapOf(),
                baseSha = "",
                pendingCommit = PendingCommit.None,
            ),
        )
    }

    init {
        // Belt-and-suspenders flush: fire the same scheduler when the tab is hidden/closed, even
        // though the redesign above already bounds the crash-loss window to a single in-flight
        // OPFS write's duration in the common case.
        scope.launch {
            while (true) {
                try {
                    jsVisibilityHiddenPromise().await<JsAny?>()
                } catch (e: Throwable) {
                    break
                }
                scheduleMarkerWrite()
            }
        }

        // Epic 1.7 (Task 1.7.2b): best-effort teardown diagnostic — logs any OPFS writes still in
        // flight at pagehide/beforeunload. This does NOT attempt to force or await completion of
        // any in-flight write and closes no crash window beyond what Story 1.7.1's
        // await-before-enqueue fix already closes; it exists purely so a real-world crash-window
        // occurrence is observable in logs rather than silent. Applies platform-wide, not gated on
        // a host directory being connected.
        scope.launch {
            while (true) {
                try {
                    jsPageHidePromise().await<JsAny?>()
                } catch (e: Throwable) {
                    break
                }
                val inFlightCount = writeQueue.pendingPaths
                if (inFlightCount > 0) {
                    println("[SteleKit] pagehide: $inFlightCount OPFS writes still in flight")
                }
            }
        }
    }

    /**
     * The OPFS path this instance is actually preloaded/storing content under
     * (`"$homeDir/$graphId"`) — the graph's opened folder, i.e. what `GraphInfo.path` and
     * `GitConfig.wikiRoot` mean on every other platform. The write-back engine
     * (`WasmGitWriteService`/`WasmGitRepository`) uses this directly instead of deriving it from
     * `GitConfig.repoRoot`, so local storage addressing never depends on what the user typed into
     * the git-sync wizard's "Local repository root path" field — that field is free to name the
     * actual git top level (which may sit above this folder when `wikiSubdir` is set), matching
     * native-platform semantics instead of requiring `repoRoot` to literally equal this path.
     *
     * Bug fix: also the graph currently wired to [hostDirectorySync] — read by `Main.kt`'s
     * `onReconnectHostDirectory`/`onConnectHostDirectory` UI callbacks (alongside [currentGraphId]),
     * which used to close over the boot-time `graphId`/`opfsGraphPath` locals instead. Those never
     * advanced when `graphManager.graphRegistry`'s collector called [switchActiveGraph] for a
     * newly-active graph, so clicking "Reconnect folder"/"Enable live folder sync" while viewing a
     * *different* graph than the one active at page load would look up/reconcile the wrong graph's
     * host connection entirely (same root cause this file's other fixes address, just for the
     * manual entry points).
     */
    fun graphRootPath(): String = "$homeDir/${currentGraphId()}"

    /** See [graphRootPath]'s doc comment — the id half of the same bug fix. */
    fun currentGraphId(): String = sessionHolder.currentOrNull?.graphId?.value ?: "default"

    suspend fun preload(graphPath: String) {
        val newGraphId = graphPath.removePrefix("$homeDir/").substringBefore("/").ifEmpty { currentGraphId() }
        sessionHolder.switchTo(OpfsGraphSlug(newGraphId)) { scope -> buildGraphSyncSession(OpfsGraphSlug(newGraphId), scope) }
        // Ephemeral graphs start empty by definition — there is nothing in OPFS to load (they're
        // never written there) and no dirty-set checkpoint to restore.
        sidecarPreloadOutcome = SidecarPreloadOutcome.Loaded(0L)
        startCheck()
        if (ephemeral) {
            finishSidecarPreload(SidecarPreloadOutcome.Loaded(0L))
            return
        }
        // The sidecar root first and on its own: `Loading` covers only its byte preload (D-131), never the text preload.
        preloadSidecarRoot(graphPath)
        try {
            loadOpfsDirectory(graphPath)
        } catch (e: Throwable) {
            println("[SteleKit] OPFS preload failed, starting with empty graph: ${e.message}")
        }
        restoreDirtySetMarker()
    }

    /** A missing sidecar root (`NotFoundError`) is `Loaded(0)`; any other failure to open it is `Failed`. */
    private suspend fun preloadSidecarRoot(graphPath: String) {
        val root = SidecarLiveSet.rootOf(graphPath)
        val dir = try {
            openDirectoryStrict(root)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            finishSidecarPreload(SidecarPreloadOutcome.Failed(e.message ?: "sidecar root unreadable"))
            return
        }
        if (dir == null) {
            finishSidecarPreload(SidecarPreloadOutcome.Loaded(0L))
            return
        }
        loadSidecarRoot(dir, root, graphPath, ::finishSidecarPreload)
        if (sidecarPreloadOutcome is SidecarPreloadOutcome.Loaded) sweepStaleTemps(graphPath, root)
    }

    /**
     * Once per preload: removes stale temp files under [root] through [StaleTempSweeper.sweepTree], under the short-lived
     * lock `stelekit-sketch-sweep:<graphId>` taken with `ifAvailable` (a tab that does not get it skips the sweep). The
     * writer lease is never taken here (D-130); a temp younger than `MAX_AGE` may be another tab's live one.
     */
    private fun sweepStaleTemps(graphPath: String, root: String) {
        val graphId = graphPath.removePrefix("$homeDir/").substringBefore("/")
        sweepJob = scope.launch {
            try {
                WebLock.tryWithLock(sweepLockName(graphId)) { StaleTempSweeper(tempSweepView, TEMP_SUFFIX).sweepTree(root) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                println("[SteleKit] stale temp sweep failed: ${e.message}")
            }
        }
    }

    /** Waits for the sweep started by the last preload; for tests. */
    internal suspend fun awaitSweep() {
        sweepJob?.join()
    }

    /** The file system as the sweeper sees it: a stale temp is deleted as a temp (no dirty entry, no host delete). */
    private val tempSweepView: FileSystem by lazy {
        object : FileSystem by this@PlatformFileSystem {
            override fun deleteFile(path: String): Boolean = deleteTempBytes(path)
        }
    }

    private suspend fun openDirectoryStrict(path: String): JsAny? {
        var dir: JsAny = getOpfsRoot()
        for (part in path.removePrefix("/").split("/")) {
            dir = try {
                getDirectoryHandle(dir, part, false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (isNotFoundError(e)) return null
                throw e
            }
        }
        return dir
    }

    private fun isNotFoundError(e: Throwable): Boolean {
        val message = e.message.orEmpty()
        return message.contains("NotFoundError", ignoreCase = true) || message.contains("could not be found", ignoreCase = true)
    }

    /**
     * Re-points this [PlatformFileSystem] (and its composed [hostDirectorySync]) at [graphPath]
     * after `GraphManager.switchGraph()` changes the active graph.
     *
     * Bug fix: [graphId] — previously read by [hostDirectorySync] via a live `graphIdProvider`
     * closure for every persisted-handle lookup, poll/write lock name, and write-through path
     * check — used to be set only once, by [preload] at startup. Switching graphs via
     * `GraphManager`'s multi-graph registry (e.g. the graph switcher) never called back into this
     * class, so `graphId` stayed pinned to whichever graph was active at page load: every write
     * for a *different* active graph (an absolute path under that graph's own root) failed
     * `HostDirectorySync`'s `repoRelativePath` prefix check against the stale `hostGraphOpfsPath`,
     * so `scheduleHostWriteThrough` silently dropped it ("no valid host-relative path") — the
     * graph looked idle/unsynced no matter what was edited.
     *
     * No-ops if [graphPath] resolves to the already-active graph — a fast-path outer guard that
     * avoids re-running [preload]'s OPFS reload/dirty-marker restore and
     * [HostDirectorySync.reconnectHostDirectory] for a no-op switch. `GraphScopedSession.switchTo`
     * (called from [preload]) already has its own, authoritative idempotency check for a
     * genuinely concurrent double-switch to the same id — this outer check is redundant with that
     * guarantee, not a replacement for it; it exists purely to skip the reload/reconnect work, not
     * to prevent constructing two live [HostDirectorySync] instances (that's `switchTo`'s job).
     * Otherwise closes the previous graph's [HostDirectorySync] session
     * ([SessionLifecycle.close] — Epic 1.1, Task 1.1.2a/b: a fresh instance replaces it wholesale,
     * rather than the old `disconnectForGraphSwitch()` resetting the same instance in place),
     * reloads this graph's own OPFS content/dirty-marker via [preload], then attempts to silently
     * resume this graph's own persisted host connection, if any, via
     * [HostDirectorySync.reconnectHostDirectory] — mirroring what [preload]/`reconnectHostDirectory`
     * already do together at startup, just re-run per switch instead of once.
     */
    suspend fun switchActiveGraph(graphPath: String) {
        val newGraphId = graphPath.removePrefix("$homeDir/").substringBefore("/")
        if (newGraphId == currentGraphId()) return
        preload(graphPath)
        hostDirectorySync.reconnectAfterGraphSwitch(newGraphId)
    }

    private fun markerPath(): String = "$homeDir/${currentGraphId()}/.stele-dirty-set.json"

    /** Crash-safe: absent or malformed marker leaves the dirty set empty, never throws. */
    private suspend fun restoreDirtySetMarker() {
        // Bug fix: clear the *previous* graph's in-memory dirtySet/baseSha/pendingCommit
        // unconditionally, before attempting to load this graph's own marker — these are single
        // shared fields, and `preload()`/`switchActiveGraph()` now re-run this per graph switch,
        // not just once at boot. The old code only cleared/overwrote them inside the `try` block
        // *after* a successful read, so switching to a graph that has never had a dirty-marker file
        // written (a brand-new or never-edited graph — the common case) hit the `?: return` below
        // and silently left the previous graph's state in place, now mislabeled under this graph's
        // own graphId.
        val gitWriteState = sessionHolder.current.gitWriteState
        gitWriteState.dirtySet.clear()
        _dirtyFileCountFlow.value = 0
        gitWriteState.baseSha = ""
        gitWriteState.pendingCommit = PendingCommit.None
        try {
            val raw = opfsReadFileAtPath(markerPath()) ?: return
            val marker = gitApiJson.decodeFromString<DirtySetMarker>(raw)
            gitWriteState.dirtySet.putAll(marker.dirtyFiles)
            _dirtyFileCountFlow.value = gitWriteState.dirtySet.size
            gitWriteState.baseSha = marker.baseSha
            gitWriteState.pendingCommit = marker.pendingCommit
        } catch (e: Throwable) {
            println("[SteleKit] dirty-set marker restore failed, starting empty: ${e.message}")
        }
    }

    /** Repo-relative path derivation matches [readFileSuspend]'s existing convention. */
    private fun recordDirty(path: String, op: DirtyOp) {
        if (path.startsWith(DOWNLOAD_PREFIX)) return
        val repoRelative = path.removePrefix("/stelekit/").substringAfter("/")
        if (repoRelative.isEmpty()) return
        val dirtySet = sessionHolder.current.gitWriteState.dirtySet
        dirtySet[repoRelative] = DirtyEntry(op, Clock.System.now().toEpochMilliseconds())
        _dirtyFileCountFlow.value = dirtySet.size
        scheduleMarkerWrite()
    }

    fun getDirtySnapshot(): Map<String, DirtyEntry> = sessionHolder.current.gitWriteState.dirtySet.toMap()

    /**
     * Epic 4.1: read-only accessor for the last-known-synced base sha (restored from the
     * `.stele-dirty-set.json` marker on [preload], advanced only by a successful [clearDirtySet]).
     * `WasmGitRepository` is the sole consumer — this keeps [baseSha] a single source of truth
     * instead of `WasmGitRepository` privately re-tracking a duplicate copy across calls.
     */
    fun getBaseSha(): String = sessionHolder.current.gitWriteState.baseSha

    /**
     * Epic 4.1: read-only accessor for the currently-staged [PendingCommit] (set by
     * [setPendingCommit]/[clearDirtySet]/[resetPendingCommit]). `WasmGitRepository` reads this at
     * `push()` time to hand `WasmGitWriteService.push()` the exact staged commit `commit()` (or an
     * auto-merge rebuild) produced, without duplicating this state privately.
     */
    fun getPendingCommit(): PendingCommit = sessionHolder.current.gitWriteState.pendingCommit

    /** Used by `commit()` (Phase 3) to persist the staged GitHub commit before `push()` runs. */
    fun setPendingCommit(commitSha: String, treeSha: String) {
        sessionHolder.current.gitWriteState.pendingCommit = PendingCommit.Staged(commitSha, treeSha)
        scheduleMarkerWrite()
    }

    /**
     * Task 3.3.2c: [WasmGitWriteService.abortMerge]'s equivalent of `GitRepository.abortMerge` —
     * resets any staged [PendingCommit] (from a completed `commit()` or an auto-merge tree
     * rebuild) back to [PendingCommit.None] without touching the dirty set, so an abandoned merge
     * attempt's staged commit/tree SHAs are never later pushed. Mirrors [clearDirtySet]'s
     * unconditional reset-to-`None`, but deliberately does NOT clear [dirtySet] or [baseSha] —
     * only a successful push does that.
     */
    fun resetPendingCommit() {
        sessionHolder.current.gitWriteState.pendingCommit = PendingCommit.None
        scheduleMarkerWrite()
    }

    /**
     * Clears the dirty set after a successful push, resets [pendingCommit] to [PendingCommit.None]
     * unconditionally (there is never a reason to pass a replacement staged value — see Task
     * 2.1.2d), and writes the marker immediately: the crash-safety-critical "clear last" write.
     */
    fun clearDirtySet(newBaseSha: String, retain: Map<String, DirtyEntry> = emptyMap()) {
        val gitWriteState = sessionHolder.current.gitWriteState
        gitWriteState.dirtySet.clear()
        // [retain] are entries a push deliberately left out (Git LFS hold-back): they were never uploaded, so they
        // must stay dirty for the next sync rather than silently drop out of tracking.
        gitWriteState.dirtySet.putAll(retain)
        _dirtyFileCountFlow.value = gitWriteState.dirtySet.size
        gitWriteState.baseSha = newBaseSha
        gitWriteState.pendingCommit = PendingCommit.None
        scheduleMarkerWrite()
    }

    /**
     * Bug fix: snapshots [graphId]/[dirtySet]/[baseSha]/[pendingCommit] synchronously, right here at
     * schedule time, rather than [writeMarkerNow] reading those fields live when the launched
     * coroutine actually runs. Every caller of [scheduleMarkerWrite] has already applied its own
     * mutation to those fields by the time it calls this — capturing now means the write always
     * persists exactly the state that was true when scheduled, tagged with the graph that was
     * active then. Without this, `switchActiveGraph()` re-running [preload]/[restoreDirtySetMarker]
     * for a *different* graph while an old graph's marker write was still in-flight (or merely
     * queued via [pendingMarkerWrite]) could execute with the live fields already flipped to the new
     * graph — persisting the wrong graph's dirty content under the wrong graph's marker path, a
     * disk-level cross-graph corruption (not just an in-memory race).
     */
    private fun scheduleMarkerWrite() {
        // Ephemeral graphs have nothing to resume across a reload (a reload IS a fresh session),
        // so there is no checkpoint to write.
        if (ephemeral) return
        val gitWriteState = sessionHolder.current.gitWriteState
        val snapshot = DirtySetMarker(
            graphId = currentGraphId(),
            baseSha = gitWriteState.baseSha,
            pendingCommit = gitWriteState.pendingCommit,
            checkpointedAtMillis = Clock.System.now().toEpochMilliseconds(),
            dirtyFiles = gitWriteState.dirtySet.toMap(),
        )
        if (gitWriteState.markerWriteInFlight) {
            gitWriteState.pendingMarkerWrite = snapshot
            return
        }
        gitWriteState.markerWriteInFlight = true
        scope.launch {
            writeMarkerNow(snapshot)
            while (true) {
                val next = gitWriteState.pendingMarkerWrite ?: break
                gitWriteState.pendingMarkerWrite = null
                writeMarkerNow(next)
            }
            gitWriteState.markerWriteInFlight = false
        }
    }

    private suspend fun writeMarkerNow(marker: DirtySetMarker) {
        val encoded = try {
            gitApiJson.encodeToString(marker)
        } catch (e: Throwable) {
            println("[SteleKit] dirty-set marker encode failed: ${e.message}")
            return
        }
        opfsWriteFile("$homeDir/${marker.graphId}/.stele-dirty-set.json", encoded)
    }

    private suspend fun loadOpfsDirectory(graphPath: String) {
        val dir = openDirectory(graphPath) ?: return
        loadFilesRecursive(dir, graphPath, graphPath)
    }

    /** The directory handle at [path] under the OPFS root, or null when any segment is missing. */
    private suspend fun openDirectory(path: String): JsAny? {
        var dir: JsAny = getOpfsRoot()
        for (part in path.removePrefix("/").split("/")) {
            dir = try {
                getDirectoryHandle(dir, part, false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                return null
            }
        }
        return dir
    }

    private suspend fun loadFilesRecursive(dirHandle: JsAny, currentPath: String, graphPath: String) {
        if (currentPath == SidecarLiveSet.rootOf(graphPath)) return // preloaded on its own by [preloadSidecarRoot]
        val entries = listOpfsEntries(dirHandle)
        for (entry in entries) {
            val name = getEntryName(entry)
            if (isIgnoredHostEntryName(name)) continue
            val path = "$currentPath/$name"
            if (isFileEntry(entry)) {
                if (isImageFile(name)) {
                    val url = readOpfsFileAsObjectUrl(entry)
                    if (url != null) blobUrlCache[path] = url
                } else {
                    val content = readOpfsFile(entry)
                    if (content != null) cache[path] = content
                }
            } else if (isDirectoryEntry(entry)) {
                loadFilesRecursive(entry, path, graphPath)
            }
        }
    }

    /**
     * The byte preload of the sidecar root (Task 1.4.7b, D-143): the live files are read into [cache] (lossless for the
     * UTF-8 JSON) only when their summed size is within `SceneLimits.maxPreloadBytes`, read from `File.size` before any
     * byte; every other file is listed by name. The result goes to [finish]: [finishSidecarPreload] for the first preload
     * (it also moves [preloadState] and the status), [recordReloadOutcome] for a lease takeover's reload.
     */
    private suspend fun loadSidecarRoot(
        rootHandle: JsAny,
        rootPath: String,
        graphPath: String,
        finish: (SidecarPreloadOutcome) -> Unit,
    ) {
        val live = mutableListOf<Pair<String, JsAny>>()
        try {
            collectSidecarEntries(rootHandle, rootPath, graphPath, live)
            var total = 0L
            for ((_, entry) in live) total += fileSize(getOpfsFile(entry))
            if (total > maxPreloadBytes) {
                finish(SidecarPreloadOutcome.TooLarge(total))
                return
            }
            var failure: String? = null
            for ((path, entry) in live) {
                val content = readOpfsFile(entry)
                if (content == null) failure = "unreadable: $path" else cache[path] = content
            }
            finish(failure?.let(SidecarPreloadOutcome::Failed) ?: SidecarPreloadOutcome.Loaded(total))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            finish(SidecarPreloadOutcome.Failed(e.message ?: "preload failed"))
        }
    }

    private suspend fun collectSidecarEntries(dirHandle: JsAny, currentPath: String, graphPath: String, live: MutableList<Pair<String, JsAny>>) {
        for (entry in listOpfsEntries(dirHandle)) {
            val name = getEntryName(entry)
            if (isIgnoredHostEntryName(name)) continue
            val path = "$currentPath/$name"
            if (isFileEntry(entry)) {
                if (SidecarLiveSet.isLive(graphPath, path)) {
                    live.add(path to entry)
                } else {
                    sidecarNamesOnly.add(path)
                    if (isImageFile(name)) readOpfsFileAsObjectUrl(entry)?.let { blobUrlCache[path] = it }
                }
            } else if (isDirectoryEntry(entry)) {
                collectSidecarEntries(entry, path, graphPath, live)
            }
        }
    }

    /**
     * Drops every cached entry of the current graph's sidecar root that has no write in flight and preloads it again, so a
     * tab that just took over the writer lease never writes over a newer file from a stale cache (UX-142).
     */
    suspend fun reloadSidecarRoot() {
        if (ephemeral) return
        val graphPath = graphRootPath()
        val root = SidecarLiveSet.rootOf(graphPath)
        fun idle(path: String) = writeQueue.tailOf(path) == null
        cache.keys.filter { SidecarLiveSet.isUnderRoot(graphPath, it) && idle(it) }.forEach(cache::remove)
        bytesCache.keys.filter { SidecarLiveSet.isUnderRoot(graphPath, it) && idle(it) }.forEach(bytesCache::remove)
        sidecarNamesOnly.removeAll { SidecarLiveSet.isUnderRoot(graphPath, it) }
        sidecarPreloadOutcome = SidecarPreloadOutcome.Loaded(0L)
        val dir = try {
            openDirectory(root)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            recordReloadOutcome(SidecarPreloadOutcome.Failed(e.message ?: "reload failed"))
            throw SidecarReloadFailed(e.message ?: "reload failed")
        } ?: return
        loadSidecarRoot(dir, root, graphPath, ::recordReloadOutcome)
        if (sidecarPreloadOutcome !is SidecarPreloadOutcome.Loaded) throw SidecarReloadFailed(sidecarPreloadOutcome.toString())
    }

    /**
     * A successful reload keeps [preloadState] as it was (a takeover is not a new availability check) unless it recovers a
     * failed one; a failed or too-large reload empties the cache, so the status goes Unavailable and writes are refused.
     */
    private fun recordReloadOutcome(outcome: SidecarPreloadOutcome) {
        if (outcome !is SidecarPreloadOutcome.Loaded || _preloadState.value is PreloadState.Failed) finishSidecarPreload(outcome)
        else sidecarPreloadOutcome = outcome
    }

    private fun isImageFile(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "svg", "avif", "heic")
    }

    actual override fun getDefaultGraphPath(): String = homeDir
    actual override fun expandTilde(path: String): String =
        if (path.startsWith("~")) path.replaceFirst("~", homeDir) else path

    actual override fun readFile(path: String): String? = cache[path]

    /**
     * BLOCKER fix (web-git-writeback architecture review): uniform byte-level content accessor
     * for git write-back's content-read call sites. [readFile] only ever consults the plain-text
     * [cache] map, so a paranoid-mode (encrypted) dirty path — stored exclusively in [bytesCache]
     * by [writeFileBytes] — was never visible to it, poisoning the entire commit batch with a
     * spurious "No cached content for dirty path" failure. [bytesCache] is checked first (a
     * paranoid-mode file is never also present in [cache]); a plain-text [cache] hit is UTF-8
     * encoded on the way out. Deliberately does NOT round-trip through `readFile(): String?` —
     * encrypted bytes are not valid UTF-8 in general, and a lossy String conversion would corrupt
     * them.
     */
    fun getContentBytes(path: String): ByteArray? = bytesCache[path] ?: cache[path]?.encodeToByteArray()

    override suspend fun readFileSuspend(path: String): String? {
        cache[path]?.let { return it }
        val owner = githubOwner.ifEmpty { return null }
        val repo = githubRepo.ifEmpty { return null }
        val branch = githubBranch
        val token = githubToken
        // Convert absolute OPFS path back to a repo-relative path.
        // OPFS paths look like /stelekit/<graphId>/<repo-relative-path>
        val repoRelative = path.removePrefix("/stelekit/").substringAfter("/")
        val rawUrl = "https://raw.githubusercontent.com/$owner/$repo/$branch/$repoRelative"
        val content = WasmSectionSyncService.githubFetch(rawUrl, token) ?: return null
        cache[path] = content
        if (!ephemeral) queueTextWrite(path, content)
        return content
    }
    actual override fun fileExists(path: String): Boolean =
        cache.containsKey(path) || bytesCache.containsKey(path) || sidecarNamesOnly.contains(path) || blobUrlCache.containsKey(path)

    private fun allKeys(): Sequence<String> = cache.keys.asSequence() + bytesCache.keys.asSequence() + sidecarNamesOnly.asSequence()

    actual override fun listFiles(path: String): List<String> =
        allKeys()
            .filter { it.startsWith("$path/") && !it.removePrefix("$path/").contains('/') }
            .map { it.removePrefix("$path/") }
            .distinct()
            .toList()
    actual override fun listDirectories(path: String): List<String> {
        val keys = allKeys().toList()
        return keys
            .filter { it.startsWith("$path/") }
            .map { it.removePrefix("$path/").substringBefore('/') }
            .filter { it.isNotEmpty() && keys.any { k -> k.startsWith("$path/$it/") } }
            .distinct()
    }

    /** The cached bytes, or the UTF-8 bytes of the cached text; null when absent. Never throws. */
    override fun readFileBytes(path: String): ByteArray? = getContentBytes(path)

    /** At most [maxBytes] bytes; a cached String is cut to `min(maxBytes, length)` characters first (D-126). */
    override fun readFilePrefix(path: String, maxBytes: Int): ByteArray? {
        bytesCache[path]?.let { return if (it.size > maxBytes) it.copyOf(maxBytes) else it }
        return cache[path]?.let { Utf8Prefix.of(it, maxBytes) }
    }

    /** A cache read where the file is held, otherwise one OPFS read that caches nothing (`backup/`, `conflicts/`, `sources/`). */
    override suspend fun readFileBytesSuspend(path: String): ByteArray? {
        getContentBytes(path)?.let { return it }
        if (ephemeral) return null
        return opfsReadSlice(path, Int.MAX_VALUE)
    }

    // ponytail: single-threaded JS — pick and write always sequential, no race
    private var pendingDownloadMimeType: String = "application/octet-stream"

    actual override fun writeFile(path: String, content: String): Boolean {
        if (path.startsWith(DOWNLOAD_PREFIX)) {
            triggerBrowserTextDownload(path.removePrefix(DOWNLOAD_PREFIX), content, pendingDownloadMimeType)
            return true
        }
        cache[path] = content
        recordDirty(path, DirtyOp.WRITE)
        if (!ephemeral) queueTextWrite(path, content)
        // Epic 4.3 (Task 4.3.1a): the fourth independent effect (web-local-folder-livesync) —
        // one-line delegation; all coalescing/freshness-check/actual-write logic lives on
        // HostDirectorySync. No-op when no host directory is connected for this graph.
        if (hostDirectorySync.hostDirHandle != null) {
            hostDirectorySync.scheduleHostWriteThrough(path, HostWritePayload.Text(content))
        }
        return true
    }

    /**
     * Task 3.3.1b: merge-time write for [WasmGitWriteService]'s GitHub non-overlapping auto-merge
     * (Story 3.3.1) — writes remote content fetched during a merge rebuild into the in-memory
     * cache and schedules the matching OPFS write, exactly like [writeFile], but deliberately does
     * NOT call [recordDirty]: auto-merged remote content is not a local edit, so re-marking it
     * dirty here would corrupt the "only push what changed locally" invariant (it would cause the
     * next commit to needlessly re-push content that already matches the remote).
     *
     * Task 4.3.1d (web-local-folder-livesync): for the identical reason, this deliberately never
     * calls `hostDirectorySync.scheduleHostWriteThrough` either — merged-in remote git content was
     * not written by the user in *this* browser tab, so pushing it back out to the host directory
     * would falsely attribute an external (GitHub-origin) change to a local edit. The host folder
     * should only ever receive content this tab's own [writeFile]/[writeFileBytes]/[deleteFile]
     * produced.
     */
    fun applyRemoteContent(path: String, content: String): Boolean {
        if (path.startsWith(DOWNLOAD_PREFIX)) return false
        cache[path] = content
        if (!ephemeral) queueTextWrite(path, content)
        return true
    }

    /**
     * Real byte-level OPFS I/O for paranoid-mode encrypted writes — previously missing entirely
     * (this class inherited [FileSystem.writeFileBytes]'s throwing default, so paranoid-mode
     * writes crashed on web). Reuses [opfsWriteFileBytes] (already used by
     * `WasmMediaAttachmentService` for attachment uploads) — no OPFS-write logic duplicated here.
     */
    override fun writeFileBytes(path: String, data: ByteArray): Boolean {
        if (path.startsWith(DOWNLOAD_PREFIX)) return downloadBytes(path.removePrefix(DOWNLOAD_PREFIX), data)
        bytesCache[path] = data
        recordDirty(path, DirtyOp.WRITE)
        if (!ephemeral) queueBytesWrite(path, data)
        // Epic 4.3 (Task 4.3.1b): same one-line delegation as writeFile, for paranoid-mode bytes.
        if (hostDirectorySync.hostDirHandle != null) {
            hostDirectorySync.scheduleHostWriteThrough(path, HostWritePayload.Bytes(data))
        }
        return true
    }

    override suspend fun pickSaveFileAsync(suggestedName: String, mimeType: String): String? {
        pendingDownloadMimeType = mimeType
        return "$DOWNLOAD_PREFIX$suggestedName"
    }

    actual override fun directoryExists(path: String): Boolean =
        path == homeDir || allKeys().any { it.startsWith("$path/") }
    actual override fun createDirectory(path: String): Boolean = true
    actual override fun deleteFile(path: String): Boolean {
        cache.remove(path)
        bytesCache.remove(path)
        sidecarNamesOnly.remove(path)
        recordDirty(path, DirtyOp.DELETE)
        if (!ephemeral) queueDelete(path)
        // Epic 4.3 (Task 4.3.1c): same one-line delegation, dispatches to flushHostWrite's
        // HostWritePayload.Delete branch (dirRemoveEntry against hostDirHandle).
        if (hostDirectorySync.hostDirHandle != null) {
            hostDirectorySync.scheduleHostWriteThrough(path, HostWritePayload.Delete)
        }
        return true
    }
    /**
     * Epic 7.1 (Task 7.1.1a): `HostRenameOp` — the seventh [FileSystem]-interface delegation touch
     * point, previously falling through to the interface default (`false`), a documented
     * pre-existing gap this phase closes (`research/architecture.md` §1). `cache`-mirroring stays
     * unconditional (applies regardless of whether host sync is active, matching every other
     * `cache` field on this class), then [HostDirectorySync.renameHostFile] is fired off
     * (`scope.launch`, matching this class's established sync-signature/async-side-effect pattern
     * for [writeFile]/[writeFileBytes]/[deleteFile]) only when a host directory is connected.
     * Returns `false` (nothing to rename) when [from] isn't present in [cache] — matches the
     * [FileSystem] interface default's contract for a non-existent source.
     */
    override fun renameFile(from: String, to: String): Boolean {
        val bytes = bytesCache[from]
        val content = cache[from]
        if (bytes == null && content == null) return false
        // A sidecar temp swap (D-121): the target is the one dirty file and the host gets one write of its final bytes.
        val finalBytes = bytes ?: content?.encodeToByteArray()
        if (bytes != null) {
            bytesCache[to] = bytes
            cache.remove(to)
            if (!ephemeral) writeQueue.enqueue(listOf(from, to)) { moveOrCopyVerify(from, to) }
        } else if (content != null) {
            cache[to] = content
            bytesCache.remove(to)
        }
        cache.remove(from)
        bytesCache.remove(from)
        sidecarNamesOnly.remove(from)
        val sidecarSwap = bytes != null || SidecarLiveSet.isUnderRoot(graphRootPath(), to)
        if (sidecarSwap) {
            dropDirty(from)
            recordDirty(to, DirtyOp.WRITE)
            if (hostDirectorySync.hostDirHandle != null && finalBytes != null) {
                hostDirectorySync.scheduleHostWriteThrough(to, HostWritePayload.Bytes(finalBytes))
            }
        } else if (hostDirectorySync.hostDirHandle != null && content != null) {
            scope.launch { hostDirectorySync.renameHostFile(from, to, content) }
        }
        return true
    }

    /** Forgets a path's dirty entry without recording a `DELETE`: a temp that never reached git or a host folder. */
    private fun dropDirty(path: String) {
        val repoRelative = path.removePrefix("/stelekit/").substringAfter("/")
        val dirtySet = sessionHolder.current.gitWriteState.dirtySet
        if (dirtySet.remove(repoRelative) != null) {
            _dirtyFileCountFlow.value = dirtySet.size
            scheduleMarkerWrite()
        }
    }

    actual override fun pickDirectory(): String? = null
    override val supportsNativeDirectoryPicker: Boolean get() = showDirectoryPickerSupported()
    // Task 1.4.7j: true only while the storage status is `Ready`, so a failed preload or an unavailable browser can never
    // let the `NewSketchProject` predicate see "no sheets" and create a v2 sheet over unread data. The classic file side
    // stays behind its own gate (Task 1.4.7o). Atomic replace is offered under the sidecar root only: a page write of
    // the graph (`MarkdownTargetWriter`) keeps its plain write on the web.
    override val supportsTempRenameWrites: Boolean get() = storageStatus.isReady
    override fun supportsAtomicReplace(path: String): Boolean =
        storageStatus.isReady && SidecarLiveSet.isUnderRoot(graphRootPath(), path)
    override val classicFileSideNeedsOptIn: Boolean get() = true

    // Story 1.4.7 (Task 1.4.7f): the durability and temp-write surface over [writeQueue]; the dirty-set and host
    // semantics are Task 1.4.7g.

    override suspend fun awaitDurable(path: String): Either<DomainError, Unit> = writeQueue.awaitDurable(path)

    /** A temp file lives in the byte cache and OPFS only: not dirty, no host write-through. */
    override fun writeTempBytes(path: String, data: ByteArray): Boolean {
        bytesCache[path] = data
        if (!ephemeral) queueBytesWrite(path, data)
        return true
    }

    override fun deleteTempBytes(path: String): Boolean {
        cache.remove(path)
        bytesCache.remove(path)
        sidecarNamesOnly.remove(path)
        if (!ephemeral) queueDelete(path)
        return true
    }

    /**
     * Moves [from]'s bytes over [to] in the caches at once and queues the OPFS move behind both paths' tails (D-121). A
     * `.json` file is kept as its decoded text (the preload's form) and every other file as bytes; the temp leaves both
     * caches and the dirty set; [to] becomes dirty once and the host folder gets one write of the final bytes.
     */
    override fun replaceFileAtomically(from: String, to: String): Boolean {
        val bytes = bytesCache[from] ?: cache[from]?.encodeToByteArray() ?: return false
        val text = if (to.endsWith(".json")) bytes.decodeToString().takeIf { it.encodeToByteArray().contentEquals(bytes) } else null
        if (text != null) {
            cache[to] = text
            bytesCache.remove(to)
        } else {
            bytesCache[to] = bytes
            cache.remove(to)
        }
        bytesCache.remove(from)
        cache.remove(from)
        sidecarNamesOnly.remove(from)
        sidecarNamesOnly.remove(to)
        dropDirty(from)
        recordDirty(to, DirtyOp.WRITE)
        if (!ephemeral) writeQueue.enqueue(listOf(from, to)) { moveOrCopyVerify(from, to) }
        if (hostDirectorySync.hostDirHandle != null) {
            hostDirectorySync.scheduleHostWriteThrough(to, HostWritePayload.Bytes(bytes))
        }
        return true
    }

    override val storageStatus: V2StorageStatus get() = computeStorageStatus()
    override val supportsHostDirectoryLink: Boolean get() = showDirectoryPickerSupported()

    // Epic 2.3 (Story 2.3.1/2.3.2): OPFS is available in every browser (Chromium, Firefox,
    // Safari) regardless of File System Access API support, so unlike
    // supportsNativeDirectoryPicker this is unconditionally true — "App storage" is always a
    // choosable UnifiedLocationPicker row on web, matching Android's own unconditional override.
    override val supportsAppOwnedStorage: Boolean get() = true

    override fun newAppOwnedGraphPath(): String = "$homeDir/${UuidGenerator.generateV7()}"

    private var pendingDirectoryPicker: kotlin.js.Promise<JsAny>? = null
    private var lastPickerError: String? = null

    override fun requestDirectoryPickerNow() {
        if (!showDirectoryPickerSupported()) return
        pendingDirectoryPicker = showDirectoryPickerPromise()
    }

    override fun consumeLastPickerError(): String? {
        val error = lastPickerError
        lastPickerError = null
        return error
    }

    /** Shared by every `showDirectoryPicker()`-based method's catch block — a user-initiated
     * cancel throws with an "abort" message and should surface no error at all. */
    private fun recordPickerErrorUnlessAborted(e: Throwable) {
        if (e.message?.contains("abort", ignoreCase = true) != true) {
            lastPickerError = e.message ?: "Failed to open the folder picker."
        }
    }

    actual override suspend fun pickDirectoryAsync(): String? {
        if (!showDirectoryPickerSupported()) return null
        val promise = pendingDirectoryPicker ?: showDirectoryPickerPromise()
        pendingDirectoryPicker = null
        return try {
            val dirHandle = promise.await<JsAny>()
            val name = getEntryName(dirHandle)
            val opfsPath = "$homeDir/$name"
            println("[SteleKit] pickDirectory: importing '$name' → '$opfsPath'")
            importUserDirToCache(dirHandle, opfsPath)
            hostDirectorySync.attachFreshHandle(dirHandle, opfsPath)
            val count = cache.keys.count { it.startsWith("$opfsPath/") }
            println("[SteleKit] pickDirectory: $count files imported to cache")
            opfsPath
        } catch (e: Throwable) {
            println("[SteleKit] showDirectoryPicker: ${e.message}")
            recordPickerErrorUnlessAborted(e)
            null
        }
    }

    /**
     * Re-points an already-tracked graph at a newly-picked host folder — reuses [existingPath]
     * (the graph's existing OPFS path) instead of deriving a new one from the picked folder's
     * name, unlike [pickDirectoryAsync]. Imports the picked folder's contents into [existingPath]
     * (merging with/overwriting whatever is already cached there) and attaches the fresh handle
     * via [HostDirectorySync.attachFreshHandle], same as a first-time link. Returns the picked
     * folder's own name (for [GraphInfo.hostDirName] display) so the UI can show which real folder
     * is linked — distinct from [existingPath], which may not share the same basename once a graph
     * has been relinked to a differently-named folder.
     *
     * Bug fix: [importUserDirToCache] only ever adds/overwrites [cache] entries for files present
     * in the newly-picked folder — it never removes entries left over under [existingPath] from
     * whatever was cached there before (a previously-linked folder, or the graph's own pre-relink
     * content). Without pruning, a file present in the old folder but absent from the new one stays
     * in [cache]/[bytesCache]/[blobUrlCache], and a subsequent edit to it would write stale
     * old-folder content into the newly-linked folder via [HostDirectorySync.scheduleHostWriteThrough]
     * — silent cross-contamination between folders. So: snapshot the cache keys scoped to
     * [existingPath] before importing, diff against what the import actually wrote, and locally
     * prune anything left over (cache maps + its OPFS-backed copy) — deliberately not through
     * [deleteFile]/`scheduleHostWriteThrough(Delete)`, since neither the abandoned old folder nor
     * the freshly-picked new folder should receive a delete for a file that, from the new folder's
     * perspective, never existed.
     */
    override suspend fun relinkHostDirectoryAsync(existingPath: String): String? {
        if (!showDirectoryPickerSupported()) return null
        val promise = pendingDirectoryPicker ?: showDirectoryPickerPromise()
        pendingDirectoryPicker = null
        return try {
            val dirHandle = promise.await<JsAny>()
            val name = getEntryName(dirHandle)
            println("[SteleKit] relinkHostDirectory: importing '$name' → '$existingPath'")
            // Bug fix: paranoid-mode (encrypted) content lives exclusively in bytesCache and
            // imported images live exclusively in blobUrlCache (see importUserDirToCache below) —
            // scanning cache.keys alone missed both, leaving exactly the leftovers this prune
            // exists to catch. Scope matches this method's own doc comment's [cache]/[bytesCache]/
            // [blobUrlCache] claim.
            val oldPaths = (cache.keys + bytesCache.keys + blobUrlCache.keys)
                .filter { it == existingPath || it.startsWith("$existingPath/") }
                .toSet()
            val importedPaths = importUserDirToCache(dirHandle, existingPath)
            val stale = oldPaths - importedPaths
            for (stalePath in stale) {
                // Copilot review: await any write already in flight for this path before
                // deleting — otherwise a late write (queued before this relink started) can
                // land after opfsDeleteFile() and silently recreate the "pruned" file.
                writeQueue.tailOf(stalePath)?.await()
                cache.remove(stalePath)
                bytesCache.remove(stalePath)
                blobUrlCache.remove(stalePath)
                queueDelete(stalePath)
                // Copilot review: also clear this path out of the git dirty set — its cache
                // content is gone, so a stale dirty entry (e.g. a pending WRITE from before the
                // relink) would otherwise make a later git-write flow try to read content that
                // no longer exists ("No cached content for dirty path") and skew the dirty count.
                recordDirty(stalePath, DirtyOp.DELETE)
            }
            if (stale.isNotEmpty()) {
                println("[SteleKit] relinkHostDirectory: pruned ${stale.size} stale cache entries")
            }
            hostDirectorySync.attachFreshHandle(dirHandle, existingPath)
            name
        } catch (e: Throwable) {
            println("[SteleKit] relinkHostDirectory: ${e.message}")
            recordPickerErrorUnlessAborted(e)
            null
        }
    }

    // Story 3.3.3: name-only preview for the "Move storage location…" picker — see the interface
    // doc for why this doesn't reuse pickDirectoryAsync/relinkHostDirectoryAsync's import+attach.
    override suspend fun pickHostFolderNamePreview(): String? {
        if (!showDirectoryPickerSupported()) return null
        val promise = pendingDirectoryPicker ?: showDirectoryPickerPromise()
        pendingDirectoryPicker = null
        return try {
            getEntryName(promise.await<JsAny>())
        } catch (e: Throwable) {
            println("[SteleKit] pickHostFolderNamePreview: ${e.message}")
            recordPickerErrorUnlessAborted(e)
            null
        }
    }

    private suspend fun importUserDirToCache(dirHandle: JsAny, currentPath: String): Set<String> {
        val imported = mutableSetOf<String>()
        val entries = listOpfsEntries(dirHandle)
        println("[SteleKit] importUserDirToCache: ${entries.size} entries in '$currentPath'")
        for (entry in entries) {
            val name = getEntryName(entry)
            if (isIgnoredHostEntryName(name)) continue
            val path = "$currentPath/$name"
            when {
                isFileEntry(entry) && isImageFile(name) -> {
                    // Copilot review: only count this path as imported when the object URL was
                    // actually created — marking it imported unconditionally let a failed read
                    // mask a stale blobUrlCache entry from a previous relink's prune diff.
                    val url = readOpfsFileAsObjectUrl(entry)
                    if (url != null) {
                        blobUrlCache[path] = url
                        imported.add(path)
                    } else {
                        println("[SteleKit] importUserDirToCache: failed to read image '$path'")
                    }
                }
                isFileEntry(entry) -> {
                    val content = readOpfsFile(entry)
                    if (content != null) {
                        cache[path] = content
                        queueTextWrite(path, content)
                        imported.add(path)
                    } else {
                        println("[SteleKit] importUserDirToCache: failed to read '$path'")
                    }
                }
                isDirectoryEntry(entry) -> imported.addAll(importUserDirToCache(entry, path))
            }
        }
        return imported
    }
    override suspend fun pickFileAsync(): String? = null

    private var pickedPath: String? = null

    /** The size of a picked file over [maxPickedBytes], whose bytes were never read. */
    private val oversizePicks = mutableMapOf<String, Long>()

    /** The largest file the picker reads into memory (`SceneLimits.maxImportBytes`); a test lowers it. */
    internal var maxPickedBytes: Long = SceneLimits.Default.maxImportBytes

    /**
     * A browser file input (the sketch import, Story 5.1.5). The bytes are read in the browser and held in [bytesCache] under a
     * synthetic path, which is returned so `readFileBytesSuspend` finds them; the next pick replaces them. The browser shows no path.
     * UNVERIFIED in a real browser: the click comes from a coroutine, so it relies on the browser's transient user activation.
     */
    override suspend fun pickFileAsync(title: String, extensions: List<String>): String? {
        val picked = pickBrowserFile(extensions.joinToString(",") { ".$it" }, maxPickedBytes.toDouble()).await<JsAny?>() ?: return null
        val path = "$PICKED_PREFIX${pickedName(picked)}"
        pickedPath?.let {
            bytesCache.remove(it)
            oversizePicks.remove(it)
        }
        // Like CanvasFileDrop: a file over the cap is never read; only its size is kept so the port refuses it for size.
        val size = pickedSize(picked).toLong()
        if (size > maxPickedBytes) oversizePicks[path] = size else bytesCache[path] = jsArrayBufferToByteArray(pickedBuffer(picked))
        pickedPath = path
        return path
    }

    override fun getFileSize(path: String): Long? = oversizePicks[path] ?: super.getFileSize(path)

    @OptIn(ExperimentalEncodingApi::class)
    private fun downloadBytes(filename: String, data: ByteArray): Boolean = try {
        triggerBrowserBytesDownload(filename, Base64.encode(data), pendingDownloadMimeType)
        true
    } catch (e: Throwable) {
        false
    }

    /**
     * Epic 3.2 (Task 3.2.2a/d): delegates to [HostDirectorySync.onHostConflict]. Wired from
     * `App.kt` alongside the other write-behind flush callbacks (not `Main.kt` — `GraphLoader` is
     * only ever constructed later, per-active-graph, inside `App.kt`'s composition; see
     * [HostDirectorySync.onHostConflict]'s doc comment for the full rationale).
     */
    override fun setOnHostConflict(callback: ((path: String, hostContent: String) -> Unit)?) {
        val resolved = callback ?: { _, _ -> }
        // Unwraps GraphRootedPath at this boundary — the common FileSystem/GraphLoader contract
        // stays plain String (see GraphRootedPath's doc comment for why the type only exists
        // inside HostDirectorySync internals).
        val adapted: (GraphRootedPath, String) -> Unit = { path, hostContent -> resolved(path.value, hostContent) }
        // Story 2.2.2: stored so buildGraphSyncSession re-supplies it to every future graph's
        // freshly constructed HostDirectorySync too — a graph switch must not silently drop this.
        onHostConflictCallback = adapted
        hostDirectorySync.onHostConflict = adapted
        // Replays any conflicts the silent-resume reconciliation walk found before App.kt's
        // composition got far enough to wire a real callback — see onHostConflict's doc comment
        // in HostDirectorySync.kt for why that window exists and used to lose conflicts silently.
        hostDirectorySync.flushPendingHostConflicts(adapted)
    }

    /**
     * Bytes-aware sibling of [setOnHostConflict]: delegates to
     * [HostDirectorySync.onHostBytesConflict]. Wired from `App.kt` alongside [setOnHostConflict],
     * for the same reason.
     */
    override fun setOnHostBytesConflict(callback: ((path: String, hostBytes: ByteArray) -> Unit)?) {
        val resolved = callback ?: { _, _ -> }
        val adapted: (GraphRootedPath, ByteArray) -> Unit = { path, hostBytes -> resolved(path.value, hostBytes) }
        onHostBytesConflictCallback = adapted
        hostDirectorySync.onHostBytesConflict = adapted
        hostDirectorySync.flushPendingHostBytesConflicts(adapted)
    }

    /**
     * Epic 4.4 (Task 4.4.1b): delegates to [HostDirectorySync.onHostWriteFailed]. Wired from
     * `App.kt` alongside [setOnHostConflict], for the same reason — `GraphLoader` only exists
     * later, per-active-graph, inside `App.kt`'s composition.
     */
    override fun setOnHostWriteFailed(callback: ((dev.stapler.stelekit.error.DomainError.FileSystemError.WriteFailed) -> Unit)?) {
        onHostWriteFailedCallback = callback
        hostDirectorySync.onHostWriteFailed = callback ?: {}
    }

    /**
     * Task 2.2.2b: one-line delegate to [HostDirectorySync.hostAccessStateFlow]'s current value —
     * satisfies the [FileSystem] interface's [graphPath]-scoped query for commonMain callers that
     * don't want to downcast to [PlatformFileSystem] to reach [hostDirectorySync] directly. [graphPath]
     * is intentionally unused: this graph's [HostDirectorySync] instance already tracks exactly one
     * graph's host-directory connection at a time (see `graphIdProvider`'s doc comment).
     */
    override suspend fun hostDirectoryAccessState(graphPath: String): HostAccessState =
        hostAccessStateFlow.value

    /**
     * Epic 5.1 (Task 5.2.1a): one-line delegate to [HostDirectorySync.hostModTimes], populated by
     * [HostDirectorySync.pollHostDirectoryOnce]/`runHostReconciliation`. [HostDirectorySync.hostModTimes]
     * itself already returns nothing meaningful (an empty/miss map) when no host directory is
     * connected, so no separate `hostDirHandle == null` check is needed here — matches this
     * method's pre-Phase-5 `null` regression behavior exactly in that case.
     */
    actual override fun getLastModifiedTime(path: String): Long? = hostDirectorySync.hostModTimes[path]

    /**
     * Epic 5.1 (Task 5.2.1b): delegates to [HostDirectorySync.listFilesWithModTimes] — a single
     * map-iteration pass instead of N synchronous [getLastModifiedTime] calls. Falls through to
     * the [FileSystem] interface's default implementation (`listFiles` + per-file
     * [getLastModifiedTime]) whenever the delegate returns empty — covers both "no host directory
     * connected" and "connected, but this directory happens to have no known entries yet."
     */
    override fun listFilesWithModTimes(path: String): List<Pair<String, Long>> {
        val delegated = hostDirectorySync.listFilesWithModTimes(path)
        return delegated.ifEmpty {
            listFiles(path).map { name -> name to (getLastModifiedTime("$path/$name") ?: 0L) }
        }
    }

    override fun registerBlobUrl(path: String, url: String) { blobUrlCache[path] = url }
    override fun resolveAssetUri(notesPath: dev.stapler.stelekit.model.EffectiveNotesPath, relativePath: String): String? =
        blobUrlCache[notesPath.child(relativePath)]

    companion object {
        private const val DOWNLOAD_PREFIX = "/_wasm_dl_/"
        private const val TEMP_SUFFIX = ".tmp"

        /** The short-lived Web Lock of the once-per-preload temp sweep of [graphId] (D-130); never the writer lease. */
        fun sweepLockName(graphId: String): String = "stelekit-sketch-sweep:$graphId"
        private const val PICKED_PREFIX = "/_wasm_pick_/"
        var githubOwner: String = ""
        var githubRepo: String = ""
        var githubBranch: String = "main"
        var githubToken: String? = null
    }
}

private fun triggerBrowserTextDownload(filename: String, content: String, mimeType: String): Unit =
    js("""(function() {
        var blob = new Blob([content], { type: mimeType });
        var url = URL.createObjectURL(blob);
        var a = document.createElement('a');
        a.href = url; a.download = filename;
        document.body.appendChild(a); a.click(); document.body.removeChild(a);
        setTimeout(function() { URL.revokeObjectURL(url); }, 1000);
    })()""")

private fun triggerBrowserBytesDownload(filename: String, base64: String, mimeType: String): Unit =
    js("""(function() {
        var binary = atob(base64);
        var bytes = new Uint8Array(binary.length);
        for (var i = 0; i < binary.length; i++) { bytes[i] = binary.charCodeAt(i); }
        var blob = new Blob([bytes], { type: mimeType });
        var url = URL.createObjectURL(blob);
        var a = document.createElement('a');
        a.href = url; a.download = filename;
        document.body.appendChild(a); a.click(); document.body.removeChild(a);
        setTimeout(function() { URL.revokeObjectURL(url); }, 1000);
    })()""")

private fun pickBrowserFile(accept: String, maxBytes: Double): kotlin.js.Promise<JsAny?> =
    js("""new Promise(function(resolve) {
        var input = document.createElement('input');
        input.type = 'file'; input.accept = accept; input.style.display = 'none';
        input.addEventListener('change', function() {
            var file = input.files && input.files[0];
            document.body.removeChild(input);
            if (!file) { resolve(null); return; }
            if (file.size > maxBytes) { resolve({ name: file.name, size: file.size, buffer: null }); return; }
            file.arrayBuffer().then(function(buffer) { resolve({ name: file.name, size: file.size, buffer: buffer }); }, function() { resolve(null); });
        });
        input.addEventListener('cancel', function() { document.body.removeChild(input); resolve(null); });
        document.body.appendChild(input);
        input.click();
    })""")

private fun pickedName(picked: JsAny): String = js("picked.name")

private fun pickedSize(picked: JsAny): Double = js("picked.size")

private fun pickedBuffer(picked: JsAny): JsAny = js("picked.buffer")

/** How the sidecar-root byte preload ended (D-131, D-143); `preloadState` of Task 1.4.7j is derived from it. */
internal sealed interface SidecarPreloadOutcome {
    /** Every live file was read; [bytes] is their summed size. A missing sidecar root is `Loaded(0)`. */
    data class Loaded(val bytes: Long) : SidecarPreloadOutcome

    /** The live files sum to [bytes], over `SceneLimits.maxPreloadBytes`; nothing was read. */
    data class TooLarge(val bytes: Long) : SidecarPreloadOutcome

    data class Failed(val cause: String) : SidecarPreloadOutcome
}

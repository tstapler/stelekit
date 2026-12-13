// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.platform

import arrow.core.Either
import arrow.core.right
import dev.stapler.stelekit.coroutines.SessionLifecycle
import dev.stapler.stelekit.db.ChangeDetectionScheduler
import dev.stapler.stelekit.db.RescanOutcome
import dev.stapler.stelekit.db.RescanReason
import dev.stapler.stelekit.error.DomainError
import dev.stapler.stelekit.git.model.DirtyEntry
import dev.stapler.stelekit.git.model.DirtyOp
import dev.stapler.stelekit.git.model.HostHandleEnvelope
import dev.stapler.stelekit.git.model.gitApiJson
import dev.stapler.stelekit.logging.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.await
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlin.js.toJsString
import kotlin.js.JsString
import kotlin.js.Promise
import kotlin.time.Clock

/** Mirrors [PlatformFileSystem]'s `homeDir` constant — duplicated (not shared) deliberately, per
 * this file's class doc comment: [HostDirectorySync] must construct/operate standalone, without
 * a reference back to [PlatformFileSystem] (architecture-review.md Blocker 1's independence goal;
 * see `HostDirectorySyncConstructionTest.kt`). */
private const val HOME_DIR = "/stelekit"

/**
 * Task 3.3.1a: relocate/link lock name for [graphId] — a namespace distinct from
 * [FolderSyncLockNaming]'s poll/write locks and `GitWriteLockNaming`'s git-push lock (research/
 * architecture.md §3.2 point 1). Top-level so it's derivable without a live [HostDirectorySync].
 */
internal fun relocateLockNameFor(graphId: String): String = "stele-relocate-$graphId"

/**
 * Smart constructor enforcing the invariant a plain `String` cannot express: every path handed to
 * [HostDirectorySync.onHostConflict] must be graph-rooted (prefixed by the graph's OPFS root, e.g.
 * `"/stelekit/g/journals/2026_08_12.md"`), never repo-relative (e.g. `"journals/2026_08_12.md"`).
 * `GraphLoader`'s `path.contains("/journals/")` journal-detection idiom silently misclassifies the
 * repo-relative form — see `HostDirectorySyncReconciliationTest.runHostReconciliation_should_PreserveFullGraphRootedPath_When_HostChangedConflictIsUnderJournalsDirectory`
 * for the regression this closes. [of] fails fast at the mistake site instead of letting a
 * mis-rooted path travel silently downstream. `opfsPath = null` skips validation, for call sites
 * (buffering-only tests) where graph-rootedness isn't the property under test.
 */
internal class GraphRootedPath private constructor(val value: String) {
    override fun toString(): String = value

    override fun equals(other: Any?): Boolean = other is GraphRootedPath && other.value == value

    override fun hashCode(): Int = value.hashCode()

    companion object {
        fun of(candidate: String, opfsPath: String?): GraphRootedPath {
            require(opfsPath == null || candidate.startsWith(opfsPath)) {
                "Expected a path rooted at graph root '$opfsPath', got '$candidate' — " +
                    "did you mean to pass the repo-relative form instead?"
            }
            return GraphRootedPath(candidate)
        }
    }
}

// Epic 5.1 (Task 5.1.2b)'s HIDDEN_POLL_BACKOFF_MULTIPLIER/OBSERVER_HEALTHY_POLL_BACKOFF_MULTIPLIER
// (both 6x) now live as ChangeDetectionScheduler.BACKOFF_MULTIPLIER, shared with the
// Android/JVM platform's GraphFileWatcher — see effectivePollIntervalMs()'s doc comment below.

internal enum class HostReconnectStage { SavedHandleLookup, FolderPermissionCheck }

/**
 * Epic 1.6 (architecture-review.md Blocker 1 remediation): standalone collaborator that owns all
 * Phase 2-7 host-directory-sync state and behavior — handle lifecycle, reconciliation, the
 * write-through queue, the poller, `FileSystemObserver` glue, both lock types, and the rename
 * protocol. [PlatformFileSystem] composes exactly one instance (`hostDirectorySync`) and delegates
 * only the seven `FileSystem`-interface touch points (`writeFile`/`writeFileBytes`/`deleteFile`/
 * `renameFile`/`getLastModifiedTime`/`listFilesWithModTimes`/`hostDirectoryAccessState`) to it —
 * no Phase 2-7 field or method is ever added to `PlatformFileSystem` itself. Mirrors this
 * codebase's existing `FileRegistry`/`GraphFileWatcher` split from `GraphLoader` on JVM/Android.
 *
 * This file currently establishes the shell (Task 1.6.1a/1.6.1b), Epic 1.7's
 * `opfsWriteDeferredFor` seam on [CacheAccess] (Task 1.7.1c), and Epic 2.1's handle retention
 * (`attachFreshHandle`/`persistHostHandle`) — every later phase in
 * `project_plans/web-local-folder-livesync/implementation/plan.md` builds its fields/methods onto
 * this class, never back onto `PlatformFileSystem`.
 */
internal class HostDirectorySync(
    /**
     * Epic 1.1 (Story 1.1.1): captured once at construction, never a live closure — `graphId`
     * is retired in favor of this plain [OpfsGraphSlug] value. `HostDirectorySync` is now the
     * per-graph unit itself: a fresh instance is constructed per graph (see [close]/
     * `SessionLifecycle`), so there is no live-read indirection left to solve — every method's
     * "which graph is this for" question has exactly one answer for this instance's entire
     * lifetime.
     */
    private val graphId: OpfsGraphSlug,
    private val cacheAccess: CacheAccess,
    /**
     * Test-only escape hatch — always `null` (the default) in production, which builds a real
     * `CoroutineScope(SupervisorJob() + Dispatchers.Default)` below. Never a constructor parameter
     * a production call site supplies; exists solely so [forTest] (Epic 1.2) can inject a
     * deterministic `TestScope`/dispatcher instead of a real one.
     */
    scopeOverride: CoroutineScope? = null,
    /**
     * Epic 2.2 (Story 2.2.1/2.2.2): every UI-facing callback this instance can fire, bundled so
     * `PlatformFileSystem.buildGraphSyncSession` supplies all five at once from its own
     * `PlatformFileSystem`-owned fields instead of five separate constructor params accreting
     * over time. `onHostConflict`/`onHostBytesConflict`/`onHostWriteFailed` are nullable — a
     * `null` here means "keep this instance's own buffering/no-op default" (see each field's own
     * doc comment below), since those three have meaningful non-identity defaults that a fresh
     * `Callbacks()` must not clobber before `PlatformFileSystem` has any real callback to supply
     * (e.g. at app boot, before a `GraphLoader` exists). `onAccessStateChanged`/
     * `onPendingCountChanged` have no such buffering need, so they default straight to no-ops.
     */
    callbacks: Callbacks = Callbacks(),
) : SessionLifecycle {

    /** See [callbacks]'s parameter doc comment. */
    data class Callbacks(
        val onAccessStateChanged: (HostAccessState) -> Unit = {},
        val onPendingCountChanged: (Int) -> Unit = {},
        val onHostConflict: ((path: GraphRootedPath, hostContent: String) -> Unit)? = null,
        val onHostBytesConflict: ((path: GraphRootedPath, hostBytes: ByteArray) -> Unit)? = null,
        val onHostWriteFailed: ((error: DomainError.FileSystemError.WriteFailed) -> Unit)? = null,
    )

    private val onAccessStateChanged = callbacks.onAccessStateChanged
    private val onPendingCountChanged = callbacks.onPendingCountChanged
    /**
     * Epic 1.1 (Story 1.1.1/1.1.2): owned internally rather than externally injected — the whole
     * instance is the per-graph session unit, so its own scope's lifetime is exactly this
     * instance's lifetime. [close] cancels it. [forTest] (Epic 1.2) is the only caller that ever
     * supplies [scopeOverride], bypassing this default for deterministic test dispatch.
     *
     * Carries a [CoroutineExceptionHandler] (mirrors `StelekitViewModel.scope`) so a fire-and-forget
     * launch's uncaught exception is logged instead of vanishing into the platform default handler.
     * Log-only — never touches [hostAccessStateFlow], since that's already set correctly by the
     * launching function's synchronous portion before the failure-prone async work runs.
     */
    override val scope: CoroutineScope = scopeOverride ?: CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e ->
            if (e !is CancellationException) {
                logger.error("Uncaught Throwable in HostDirectorySync coroutine: ${e::class.simpleName}: ${e.message}", e)
            }
        },
    )

    /**
     * Epic 1.1 (Story 1.1.2): implements [SessionLifecycle.close] — tears down this instance's
     * poller and cancels its own [scope], so no coroutine this instance ever launched can touch
     * any subsequently-constructed instance's state. Retires the old `disconnectForGraphSwitch()`
     * manual field-by-field reset: there is nothing left to null out once the whole instance is
     * discarded by the caller (`PlatformFileSystem.switchActiveGraph`, Task 1.1.2b) in favor of a
     * fresh one. Safe to call at most once per instance, per [SessionLifecycle]'s contract.
     *
     * Also disconnects any live [hostChangeObserver] — a browser-side `FileSystemObserver` is not
     * a coroutine, so [scope]'s cancellation alone would never stop it from holding this whole
     * instance alive (via the closure `startHostChangeObserver` captured) and continuing to invoke
     * its callback (itself a no-op once [scope] is cancelled, but a needless live reference to a
     * discarded graph's directory all the same).
     */
    override fun close() {
        reconnectGeneration++
        reconnectHandle = null
        reconnectGraphId = null
        stopHostDirectoryPolling()
        hostChangeObserver?.let { disconnectObserver(it) }
        hostChangeObserver = null
        observerConfirmedActive = false
        scope.cancel()
    }
    /**
     * Routes host-sync diagnostics through the app's in-app "App Logs" screen
     * ([dev.stapler.stelekit.logging.LogManager]), not just the browser devtools console — every
     * `println` in this file used to be devtools-only, which meant permission-state transitions,
     * poller/observer failures, and reconciliation summaries were invisible to a user diagnosing a
     * sync issue from inside the app itself.
     */
    private val logger = Logger("HostDirectorySync")

    // ── Epic 2.1 (Story 2.1.1): retain the freshly picked handle + persist it to IndexedDB ────
    // `internal` rather than `private`: HostDirectorySyncHandleRetentionTest.kt (wasmJsTest, friend
    // source set of wasmJsMain) asserts on these directly per validation.md's acceptance criteria
    // ("hostDirectorySync.hostDirHandle is set to..."); still invisible to any consumer outside
    // this module.
    internal var hostDirHandle: JsAny? = null
    internal var hostGraphOpfsPath: String? = null
    private var reconnectHandle: Pair<JsAny, String>? = null
    private var reconnectGraphId: String? = null
    private var reconnectGeneration = 0

    // ── Epic 2.2 (Task 2.2.1b): current HostAccessState, observed by commonMain UI ────────────
    /**
     * Mirrors [HostAccessState.NotApplicable]'s "no host directory" default until
     * [reconnectHostDirectory]/[requestHostDirectoryAccess]/[connectHostDirectory] resolves
     * otherwise. `FolderSyncStatusBadge` (Epic 2.3) collects [hostAccessStateFlow] via `App.kt`'s
     * nullable `StateFlow` parameter — mirrors [PlatformFileSystem]'s `dirtyFileCountFlow` pattern.
     */
    private val _hostAccessStateFlow = MutableStateFlow<HostAccessState>(HostAccessState.NotApplicable)
    val hostAccessStateFlow: StateFlow<HostAccessState> = _hostAccessStateFlow.asStateFlow()

    /**
     * Observability Plan (plan.md): logs every permission-state transition, old → new, per the
     * plan's "Logs" bullet — the state itself is also exposed reactively via [hostAccessStateFlow]
     * for UI consumption, but the plan calls for a println line at each transition too.
     */
    private fun setHostAccessState(newState: HostAccessState) {
        val old = _hostAccessStateFlow.value
        if (old != newState) {
            // Diagnostic: hostGraphOpfsPath included because "Granted" alone doesn't reveal which
            // OPFS root the connected handle resolves against — a mismatch here (vs. the graph's
            // own OPFS path, printed separately by Main.kt's opfsGraphPath log) is exactly what
            // makes every write silently defer forever (see repoRelativePath's doc comment).
            logger.info("host access state: $old -> $newState (hostGraphOpfsPath=$hostGraphOpfsPath)")
        }
        _hostAccessStateFlow.value = newState
        onAccessStateChanged(newState)
    }

    /**
     * Epic 4.1/4.2: live count of [hostWritePending], updated by [updatePendingCount] on every
     * enqueue/dequeue (both [scheduleHostWriteThrough]'s coalescing scheduler and
     * [runHostReconciliation]'s `BrowserOnlyNeedsPush` dispatch). Was a permanently-`0` stub
     * (Task 2.3.1c) until this queue became real — `App.kt`/`Main.kt`'s wiring is unchanged, only
     * this field's backing implementation.
     */
    private val _hostWritePendingCountFlow = MutableStateFlow(0)
    val hostWritePendingCountFlow: StateFlow<Int> = _hostWritePendingCountFlow.asStateFlow()

    private fun updatePendingCount() {
        val count = hostWritePending.size
        _hostWritePendingCountFlow.value = count
        onPendingCountChanged(count)
    }

    // ── Epic 4.1 (Task 4.1.1a): per-path write-through coalescing state ───────────────────────
    /** Paths whose flush cycle currently owns [scheduleHostWriteThrough]'s coalescing loop. */
    private val hostWriteInFlight = mutableSetOf<String>()

    /**
     * Repo-relative paths [pollHostDirectoryOnce]'s own-write suppression (HostDirectorySync.kt's
     * `visit` doc comment, Task 5.1.1c) skipped entirely while owned by [hostWriteInFlight] — an
     * external change landing on the same path during that window is otherwise lost forever,
     * since the skip never refreshes [hostModTimes]/[hostFileSizes]/the cache and there's no
     * second chance to notice it. [repollIfSuppressedDuringFlush], called from both
     * [scheduleHostWriteThrough]'s and [retryStuckHostWrites]'s `finally` blocks (either can own
     * the in-flight flush that cleared [hostWriteInFlight] for a path), re-polls any path recorded
     * here once its own flush clears, bounding the loss window to "one extra poll" rather than
     * "silently dropped."
     */
    private val hostWriteSuppressedDuringFlush = mutableSetOf<String>()

    /**
     * Paths that received a new [scheduleHostWriteThrough] call while already in
     * [hostWriteInFlight] — a set (not a scalar), since multiple paths can be independently
     * mid-flush concurrently, unlike [PlatformFileSystem]'s single marker-write scheduler.
     * `internal` so [HostDirectorySyncWriteThroughTest] can assert coalescing state directly.
     */
    internal val hostWriteDirtyDuringFlush = mutableSetOf<String>()

    /**
     * The most recently scheduled [HostWritePayload] for a repo-relative path — [flushHostWrite]
     * reads this fresh immediately after its own first suspension point (the proactive permission
     * check), so a coalesced update that lands while a flush attempt is already suspended there is
     * folded into that *same* in-flight write rather than requiring a redundant follow-up one; see
     * [scheduleHostWriteThrough]'s doc comment for the full "exactly one write of the latest
     * content" rationale (Story 4.1.1's coalescing acceptance criterion).
     */
    internal val hostWriteLatestPayload = mutableMapOf<String, HostWritePayload>()

    /**
     * Epic 7.1 (Task 7.1.1a): completion signal for [scheduleHostWriteThrough]'s in-flight flush
     * cycle for a given repo-relative path — lets [renameHostFile] await the *specific* flush it
     * just enqueued for the rename's new path before proceeding to verify/delete, rather than
     * merely knowing the write was scheduled (`scheduleHostWriteThrough` itself is fire-and-forget
     * from a synchronous caller's perspective — `writeFile`/`writeFileBytes`/`deleteFile` never
     * needed to await it before this Epic). Reuses [hostWriteInFlight]'s exact coalescing
     * lifecycle: a path's entry here is created the instant the first (non-coalesced)
     * [scheduleHostWriteThrough] call for that path is issued, and is removed + completed only
     * once the owning flush cycle's do-while loop — including every coalesced follow-up — has
     * fully finished. A call that arrives mid-flight and merely coalesces
     * ([hostWriteDirtyDuringFlush]) receives that *same* [Deferred], which therefore only
     * resolves once its own coalesced payload has actually been flushed too.
     */
    private val hostWriteCompletion = mutableMapOf<String, CompletableDeferred<Unit>>()

    // ── Epic 4.2 (Task 4.2.1a): freshness-check baseline ───────────────────────────────────────
    /**
     * Last-known host content hash per absolute OPFS path (same key convention as
     * [hostModTimes]/[hostFileSizes]), consulted by [flushHostWrite]'s pre-write freshness check
     * for [HostWritePayload.Text] payloads. An absent entry means "no baseline yet" — the check
     * always proceeds (never blocks) rather than treating absence as a conflict. `internal` so
     * tests can seed a baseline directly.
     */
    internal val hostContentHashes: MutableMap<String, Int> = mutableMapOf()

    // ── Epic 4.4 (Task 4.4.1a/b): write-through failure surfacing ─────────────────────────────
    /**
     * `true` while a write-through flush is failing for a reason that is *not* permission loss
     * and *not* a stale/moved handle (`NotFoundError`) — i.e. a genuinely transient failure (quota,
     * brief I/O blip) observed while a permission re-query still confirms `"granted"`. This is the
     * signal [Task 4.4.1c's `SyncDegraded`][dev.stapler.stelekit.ui.components.folderSyncBadgeContent]
     * distinguishes from ordinary in-flight syncing. Reset to `false` on the next successful
     * [flushHostWrite].
     */
    private val _hostWriteStuckFlow = MutableStateFlow(false)
    val hostWriteStuckFlow: StateFlow<Boolean> = _hostWriteStuckFlow.asStateFlow()

    /**
     * Task 4.4.1b: settable callback (mirrors [onHostConflict]'s settable-`var` pattern), invoked
     * once per failed [flushHostWrite] attempt regardless of how the failure was classified. Set
     * from `App.kt` to a small forwarding method on `GraphLoader` that reuses its existing
     * `writeErrors` channel — no new error surface. Defaults to a no-op so production code that
     * never wires a graph (or tests) still compiles and runs safely.
     */
    internal var onHostWriteFailed: (error: DomainError.FileSystemError.WriteFailed) -> Unit =
        callbacks.onHostWriteFailed ?: {}

    // ── Epic 3.2 (Task 3.2.2a/c): reconciliation dispatch collaborators ───────────────────────
    /**
     * Forward-declared per Epic 4.1's design (Task 3.2.2c) — Epic 4.1 (not yet implemented) will
     * add the flush/scheduling logic that drains this queue; Epic 3.2 only needs the field to
     * exist so `runHostReconciliation`'s `BrowserOnlyNeedsPush` branch has somewhere to enqueue.
     * `internal` (not `private`) so `HostDirectorySyncReconciliationTest.kt` (wasmJsTest, friend
     * source set) can assert on it directly, per validation.md's acceptance criteria.
     */
    internal val hostWritePending = mutableMapOf<String, DirtyEntry>()

    /**
     * Task 3.2.2a: constructor-injected-in-spirit but exposed as a settable `var` rather than a
     * constructor parameter — `hostDirectorySync` is composed into `PlatformFileSystem` in a
     * field initializer, before `GraphLoader` exists (`GraphLoader` is only ever constructed
     * later, per-active-graph, inside `App.kt`'s composition — see `RepositorySet.createGraphLoader`
     * usage). A constructor param with a real default would therefore permanently stay the no-op
     * default in production. Defaults to a no-op so tests/production code that never sets it
     * still compile and run safely. Set from `App.kt` alongside the other `FileSystem` write-behind
     * callbacks (`setOnFlushPreWrite`/`setOnFlushComplete`/`setOnFlushFailed`) via the matching
     * `FileSystem.setOnHostConflict` no-op-default interface method — mirrors this codebase's
     * established convention for wiring a `GraphLoader` callback into the platform layer without
     * `HostDirectorySync`/`PlatformFileSystem` importing `GraphLoader` directly (architecture-review.md
     * Blocker 1's independence goal). See [PlatformFileSystem]'s `setOnHostConflict` override.
     *
     * `reconnectHostDirectory`'s silent-resume path launches [runHostReconciliation]
     * non-blocking (Story 3.4.2) at app boot, before `Main.kt` even calls `ComposeViewport` —
     * well before `App.kt`'s composition can construct a `GraphLoader` and wire the real
     * callback via `setOnHostConflict`. Any conflict the walk finds in that window used to be
     * dispatched straight into this no-op default and lost forever — no snackbar, no sidebar
     * badge, nothing — because [runHostReconciliation] never revisits an already-visited path
     * on a later poll ([hostModTimes]/[hostFileSizes] mark it "seen" either way. The default
     * now buffers into [pendingHostConflicts] instead of discarding; [flushPendingHostConflicts]
     * replays the buffer the moment a real callback is set.
     */
    internal var onHostConflict: (path: GraphRootedPath, hostContent: String) -> Unit = callbacks.onHostConflict
        ?: { path, hostContent ->
            pendingHostConflicts += path to hostContent
            mirrorPendingHostConflictCount(pendingHostConflicts.size)
        }

    private val pendingHostConflicts = mutableListOf<Pair<GraphRootedPath, String>>()

    /** Test-observation seam: lets Playwright/e2e specs assert the race window buffered, then drained. */
    internal val pendingHostConflictCount: Int get() = pendingHostConflicts.size

    /**
     * Replays any conflicts that arrived while [onHostConflict] was still its buffering default
     * (see that property's doc comment), then clears the buffer. Called from
     * `PlatformFileSystem.setOnHostConflict` immediately after it assigns the real callback.
     */
    internal fun flushPendingHostConflicts(callback: (path: GraphRootedPath, hostContent: String) -> Unit) {
        if (pendingHostConflicts.isEmpty()) return
        val buffered = pendingHostConflicts.toList()
        pendingHostConflicts.clear()
        mirrorPendingHostConflictCount(0)
        buffered.forEach { (path, hostContent) -> callback(path, hostContent) }
    }

    /**
     * Bytes-aware sibling of [onHostConflict] for `.md.stek` (paranoid-mode) content — fired from
     * the `.md.stek` branch's `ReconciliationOutcome.HostOnlyNew` case so a new encrypted
     * host-directory file is surfaced to the DB/UI the same way its plaintext counterpart already
     * is, instead of only landing in OPFS/cache. String-typed [onHostConflict] can't carry
     * ciphertext (that's exactly what the `.md.stek HostChangedConflict` branch's doc comment
     * explains adversarial-review.md Blocker 4 forbids), so this callback carries raw
     * [ByteArray] instead and lets the caller (`GraphLoader`, the only holder of [CryptoLayer])
     * decrypt before forwarding to [emitExternalFileChange]. Mirrors [onHostConflict]'s
     * buffering-default pattern for the identical app-boot race window — see that property's doc
     * comment.
     */
    internal var onHostBytesConflict: (path: GraphRootedPath, hostBytes: ByteArray) -> Unit =
        callbacks.onHostBytesConflict ?: { path, hostBytes ->
            pendingHostBytesConflicts += path to hostBytes
            mirrorPendingHostBytesConflictCount(pendingHostBytesConflicts.size)
        }

    private val pendingHostBytesConflicts = mutableListOf<Pair<GraphRootedPath, ByteArray>>()

    /** Test-observation seam, mirrors [pendingHostConflictCount]. */
    internal val pendingHostBytesConflictCount: Int get() = pendingHostBytesConflicts.size

    /** Mirrors [flushPendingHostConflicts] for the bytes-aware buffer. */
    internal fun flushPendingHostBytesConflicts(callback: (path: GraphRootedPath, hostBytes: ByteArray) -> Unit) {
        if (pendingHostBytesConflicts.isEmpty()) return
        val buffered = pendingHostBytesConflicts.toList()
        pendingHostBytesConflicts.clear()
        mirrorPendingHostBytesConflictCount(0)
        buffered.forEach { (path, hostBytes) -> callback(path, hostBytes) }
    }

    /**
     * Task 3.1.2b: the last [ReconciliationSummary] produced by [runHostReconciliation], read by
     * UI wiring (`FolderSyncSettings`'s `onConnect` callback) after [connectHostDirectory]
     * resolves, so the reconciliation summary screen can show real per-category counts rather
     * than only the `println` observability line. `null` until the first reconciliation runs.
     */
    internal var lastReconciliationSummary: ReconciliationSummary? = null

    // ── Epic 5.1 (Story 3.4.1 + 5.1.1/5.1.2): mtime/size reconciliation/poller baseline ────────
    /**
     * Originally forward-declared by Story 3.4.1 so [runHostReconciliation]'s mtime/size
     * pre-filter had somewhere to read/write a baseline; Epic 5.1's [pollHostDirectoryOnce] now
     * shares this same map, so reconciliation and the poller never drift against two independent
     * baselines. Keyed by absolute OPFS path (matching `hostVisitedPaths`/`cacheAccess.keysUnder`'s
     * path shape). Empty until the first reconciliation/poll populates an entry for a given path —
     * an absent entry is always treated as "no baseline, must read content," never as "unchanged."
     * [PlatformFileSystem.getLastModifiedTime] delegates directly to this map (Task 5.2.1a).
     */
    internal val hostModTimes: MutableMap<String, Long> = mutableMapOf()

    /** Sibling baseline to [hostModTimes] — see that field's doc comment. */
    internal val hostFileSizes: MutableMap<String, Long> = mutableMapOf()

    // ── Epic 5.1 (Story 5.1.2)/5.2 (Story 5.2.2): HostDirectoryPoller + observer state ─────────
    /**
     * The **base** poll interval (Task 5.1.2a) — used as-is only when the tab is visible *and*
     * `FileSystemObserver` is not confirmed active; the timer loop never reads this directly,
     * only [effectivePollIntervalMs] (via [scheduler]). Default confirmed by Epic 5.5's
     * large-graph benchmark — see `HostDirectoryPollerBenchmarkTest`'s class doc comment for the
     * measured numbers this default is based on.
     */
    private var hostPollIntervalMs: Long = 10_000L

    /**
     * Owns the "when do we rescan the host directory" triggering/backoff decision — shared with
     * the Android/JVM platform's `GraphFileWatcher` (see [ChangeDetectionScheduler]'s class doc
     * comment). [startHostDirectoryPolling] starts it; [handleObserverRecords] and the
     * visibility-regain loop in [init] both call [ChangeDetectionScheduler.hint] instead of
     * polling directly, so a stale first look (the host directory handle momentarily lagging a
     * write) gets a short bounded burst of fast follow-up rescans instead of waiting for the next
     * unrelated signal or the full poll interval — closing the same "external file doesn't load
     * for a long time" gap this fix closes on Android.
     *
     * `onRescan` below reproduces each trigger's *exact* prior per-source behavior rather than a
     * single unified one, since the three original call sites were NOT symmetric: Timer ticks are
     * `WebLock`-guarded and also drive [retryStuckHostWrites] (matching the original timer loop's
     * body); Signal/FollowUp rescans are deliberately **not** `WebLock`-guarded, matching
     * [handleObserverRecords]'s original unlocked behavior; Resume (visibility-regain) **is**
     * `WebLock`-guarded, matching that loop's original behavior. See [runLockedRescan]/
     * [runTimerTriggeredRescan].
     */
    private val scheduler = ChangeDetectionScheduler(baseIntervalMs = hostPollIntervalMs) { reason ->
        val handle = hostDirHandle
        val opfsPath = hostGraphOpfsPath
        if (handle == null || opfsPath == null) {
            // Previously a silent `?: continue` in the timer loop alone — indistinguishable in
            // logs from a healthy connection between ticks. A permanently-null handle/path here
            // (e.g. connectHostDirectory never completed, or a reconnect cleared state without
            // restarting polling) makes every tick a no-op forever, which reads to the user as
            // "external changes never sync" rather than "delayed."
            logger.warn(
                "HostDirectoryPoller tick skipped: hostDirHandle=${handle != null} " +
                    "hostGraphOpfsPath=${opfsPath != null}",
            )
            RescanOutcome(foundChange = false)
        } else {
            when (reason) {
                RescanReason.Timer -> runTimerTriggeredRescan(handle, opfsPath)
                RescanReason.Resume -> runLockedRescan(handle, opfsPath, "visibility-regain poll")
                RescanReason.Signal, RescanReason.FollowUp ->
                    RescanOutcome(foundChange = pollHostDirectoryOnce(handle, opfsPath))
            }
        }
    }

    /**
     * Kept current by the dedicated tracking loop in [init]. `internal` (not `private`) — mirrors
     * this class's established "internal for direct test assertion/injection" convention (see
     * [hostWriteDirtyDuringFlush]/[hostContentHashes]) so [HostDirectoryPollerBenchmarkTest]'s
     * Story 5.5.2 virtual-time tests can force the hidden-tab case directly rather than driving a
     * real `document.visibilityState` transition. Forwarded to [scheduler] so
     * [effectivePollIntervalMs] reflects it immediately, including when a test sets this field
     * directly before ever calling [startHostDirectoryPolling].
     */
    internal var isTabHidden = false
        set(value) {
            field = value
            scheduler.setSlow(value)
        }

    /**
     * Set `true` the instant [startHostChangeObserver]'s `FileSystemObserver` construction +
     * `observe()` (Task 5.2.2a) complete without throwing; left `true` for the life of the
     * connection (ADR-002's "fast path" framing — never re-demoted to primary on a quiet period).
     * Stays `false` when `fileSystemObserverSupported()` is `false` or construction/`observe()`
     * throws. `internal` for the same Story 5.5.2 testability reason as [isTabHidden]. Forwarded
     * to [scheduler] — see that field's doc comment.
     */
    internal var observerConfirmedActive = false
        set(value) {
            field = value
            scheduler.setObserverHealthy(value)
        }

    /**
     * Retained so a future feature-detect-gated teardown has something to disconnect — not
     * required this phase (Task 5.2.2a's doc note), but avoids a dangling reference leak.
     */
    private var hostChangeObserver: JsAny? = null

    /**
     * Task 5.1.2b: the actual delay [startHostDirectoryPolling]'s timer loop sleeps for on its
     * next tick — delegates to [ChangeDetectionScheduler.effectiveIntervalMs], which applies
     * `hostPollIntervalMs * backoffMultiplier`, where `backoffMultiplier` is 6x (never compounded)
     * when [isTabHidden] and/or [observerConfirmedActive] — the two backoff reasons do not
     * compound (Story 5.1.2's third acceptance criterion; see [ChangeDetectionScheduler]'s
     * `effectiveIntervalMs` for the shared implementation). Recomputed fresh on every call, never
     * cached, so a visibility/observer-health change takes effect starting the very next tick, not
     * retroactively. `internal` so [HostDirectoryPollerBenchmarkTest] can assert the computed
     * value directly.
     */
    internal fun effectivePollIntervalMs(): Long = scheduler.effectiveIntervalMs()

    /**
     * Task 5.1.2a: starts the timer loop that keeps [hostModTimes]/[hostFileSizes]/cache current
     * independent of any caller (the async source satisfying `FileRegistry`/`GraphFileWatcher`'s
     * synchronous contract — see [pollHostDirectoryOnce]'s doc comment). Called from
     * [connectHostDirectory]/[reconnectHostDirectory]'s success paths. Cancels any
     * previously-running loop first, so calling this twice on the same instance never runs two
     * overlapping loops. `internal` so tests can start it directly against a pre-seeded
     * [hostDirHandle]/[hostGraphOpfsPath] (Story 5.5.2's virtual-time benchmarks).
     */
    internal fun startHostDirectoryPolling() {
        scheduler.start(scope)
    }

    /** Stops the timer loop started by [startHostDirectoryPolling] — called when [hostDirHandle] is disconnected. */
    internal fun stopHostDirectoryPolling() {
        scheduler.stop()
    }

    /**
     * Task 3.3.2a: full stop for a caller (Story 3.3.2's
     * [dev.stapler.stelekit.db.WasmJsGraphMoveQuiesceStrategy]) that must not let a poll tick race
     * a relocate's file copy — distinct from [isTabHidden]'s visibility-driven cadence *backoff*,
     * which still polls, just less often.
     */
    internal fun pausePolling() {
        stopHostDirectoryPolling()
    }

    /**
     * Resumes polling paused by [pausePolling]. A no-op when no host directory is connected
     * ([hostDirHandle]/[hostGraphOpfsPath] unset) — e.g. a relocate away from a linked host
     * folder completed and there is nothing left to poll.
     */
    internal fun resumePolling() {
        if (hostDirHandle != null && hostGraphOpfsPath != null) {
            startHostDirectoryPolling()
        }
    }


    /**
     * Epic 6.2 (Task 6.2.1b): leader-for-one-tick — a `null` [WebLock.tryWithLock] result means
     * another tab already holds this graph's poll lock for this tick; that is a silent skip (OPFS
     * is cross-tab-shared, so this tab's own next tick, or its next `cache` read, sees the
     * winner's result), never an error or user-visible event. Shared by [runTimerTriggeredRescan]
     * (Timer) and the visibility-regain loop's [ChangeDetectionScheduler] hint (Resume) — the two
     * original call sites that were already `WebLock`-guarded before this dispatch. [logPrefix]
     * reproduces each original call site's exact log text (`"HostDirectoryPoller tick"` /
     * `"visibility-regain poll"`).
     */
    private suspend fun runLockedRescan(handle: JsAny, opfsPath: String, logPrefix: String): RescanOutcome {
        var changed = false
        val acquired = WebLock.tryWithLock(FolderSyncLockNaming.pollLockNameFor(graphId)) {
            changed = pollHostDirectoryOnce(handle, opfsPath)
        }
        if (acquired == null) {
            logger.debug("$logPrefix skipped: poll lock held by another tab")
        }
        return RescanOutcome(foundChange = changed)
    }

    /**
     * Reproduces the original timer loop's tick body exactly: [runLockedRescan] (the `WebLock`
     * critical section), then unconditionally — even on a lost lock race —
     * [retryStuckHostWrites] (BUG fix, unchanged: a transient `flushHostWrite` failure previously
     * left `repoRelative` queued in `hostWritePending` forever with nothing re-attempting it;
     * retrying here piggybacks on this already-running per-tab timer tick —
     * [effectivePollIntervalMs] acts as the retry backoff — without a second timer loop). The
     * outer catch (permission re-query + [hostAccessStateFlow] update on a failing tick) is also
     * unchanged from the original timer loop.
     */
    private suspend fun runTimerTriggeredRescan(handle: JsAny, opfsPath: String): RescanOutcome = try {
        val outcome = runLockedRescan(handle, opfsPath, "HostDirectoryPoller tick")
        retryStuckHostWrites()
        outcome
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        // Bug fix (unchanged): a poll tick can fail because the browser silently demoted this
        // handle's permission back to "prompt" (e.g. after the tab was backgrounded) — re-query
        // the handle's actual permission here and mirror it into hostAccessStateFlow so the badge
        // honestly falls back to "Reconnect folder"/"Grant access" instead of leaving
        // hostAccessStateFlow stuck at Granted with every subsequent tick failing the same way.
        logger.warn("HostDirectoryPoller tick failed: ${e.message}", e)
        val handleForRequery = hostDirHandle
        if (handleForRequery != null) {
            val permission = queryHandlePermission(handleForRequery)
            if (permission != "granted") {
                setHostAccessState(mapPermissionResultToAccessState(permission))
            }
        }
        RescanOutcome(foundChange = false)
    }

    /**
     * Task 5.2.2a: constructs a `FileSystemObserver` (per ADR-002) and starts observing [handle]
     * recursively when the browser supports it, so external changes are detected roughly one
     * event-loop tick after they happen instead of waiting for the next timer tick. Sets
     * [observerConfirmedActive] `true` only when both construction and `observe()` complete
     * without throwing; `false` when unsupported or either step fails. [observeHandle] propagates
     * a failing `observe()` call (it does not swallow it) so a real-world failure — e.g. a
     * browser that supports the `FileSystemObserver` constructor but rejects `recursive: true`
     * observation for a local-disk handle obtained via `showDirectoryPicker()` — is caught here
     * and correctly demotes [observerConfirmedActive] to `false` instead of leaving a false
     * "healthy" signal in place for the life of the connection.
     */
    private suspend fun startHostChangeObserver(handle: JsAny) {
        if (!fileSystemObserverSupported()) {
            observerConfirmedActive = false
            return
        }
        try {
            val observer = newFileSystemObserver { records -> scope.launch { handleObserverRecords(records) } }
            observeHandle(observer, handle, recursive = true)
            hostChangeObserver = observer
            observerConfirmedActive = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logger.warn("FileSystemObserver setup failed: ${e.message}", e)
            observerConfirmedActive = false
        }
    }

    /**
     * Task 5.2.2b: dispatch entry point for [startHostChangeObserver]'s `FileSystemObserver`
     * callback. Iterates [records] (a plain JS array) via [jsRecordsLength]/[jsRecordsGet], reading
     * each record's [changeRecordType]/[changeRecordRelativePath] for observability, then hints
     * [scheduler] (`RescanReason.Signal`) rather than polling directly — the scheduler's own
     * unlocked Signal branch (see that field's doc comment) reproduces this callback's original
     * unlocked [pollHostDirectoryOnce] behavior, run once per callback invocation rather than once
     * per record (a targeted single-file variant scoped to `relativePathComponents` would be a
     * tighter v1, but the full walk is an acceptable simplification here per the plan — its own
     * mtime/size pre-filter, Task 5.1.1b, already makes a redundant full-tree walk cheap for every
     * path except the one(s) that actually changed). A stale first look now also earns a short
     * bounded burst of fast follow-up rescans (the scheduler's own contribution — see that field's
     * doc comment) instead of only the next unrelated signal or full poll interval. Never lets an
     * exception escape uncaught — a broken observer callback must not silently stop future change
     * delivery.
     */
    private suspend fun handleObserverRecords(records: JsAny) {
        hostDirHandle ?: return
        hostGraphOpfsPath ?: return
        try {
            val count = jsRecordsLength(records)
            for (i in 0 until count) {
                val record = jsRecordsGet(records, i)
                val type = changeRecordType(record)
                val relativePath = changeRecordRelativePath(record).joinToString("/")
                logger.debug("FileSystemObserver record: type=$type path=$relativePath")
            }
            scheduler.hint(RescanReason.Signal)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logger.warn("handleObserverRecords failed: ${e.message}", e)
        }
    }

    init {
        // Task 5.1.2b: keeps isTabHidden current — a state-tracking sibling to
        // PlatformFileSystem.kt's existing one-shot hidden-flush loop and this class's own
        // Story 5.3.1 visible-poll loop below; all three independently await the same two interop
        // promises for different purposes (this codebase's "narrow, single-purpose loop per
        // concern" idiom, see Pattern Decisions "Poll cadence policy"). In environments with no
        // `document` (some test runners), the awaited promises simply never resolve, so this loop
        // harmlessly never advances past its first suspension point.
        scope.launch {
            while (isActive) {
                jsVisibilityHiddenPromise().await<JsAny?>()
                isTabHidden = true
                jsVisibilityVisiblePromise().await<JsAny?>()
                isTabHidden = false
            }
        }

        // Epic 5.3 (Task 5.3.1a): visibility-regain immediate recheck — independent of the timer
        // loop's own steady-state cadence (Story 5.1.2's effectivePollIntervalMs/isTabHidden
        // backoff) and independent of PlatformFileSystem's unrelated hidden-flush loop (git
        // dirty-marker flush on tab hide, PlatformFileSystem.kt:99-108). Hints scheduler
        // (RescanReason.Resume) rather than polling directly — runLockedRescan reproduces this
        // loop's original WebLock-guarded behavior exactly (see scheduler's doc comment).
        scope.launch {
            while (isActive) {
                jsVisibilityVisiblePromise().await<JsAny?>()
                if (hostDirHandle == null || hostGraphOpfsPath == null) continue
                scheduler.hint(RescanReason.Resume)
            }
        }
    }

    /**
     * Small constructor-injected interface [HostDirectorySync] uses to read/write
     * `PlatformFileSystem`'s `cache`/`bytesCache` without owning either map — keeps `cache`/
     * `bytesCache` themselves on `PlatformFileSystem` (they also back non-host-synced reads/writes)
     * while giving this class the narrow access it needs (architecture-review.md Blocker 1
     * remediation). The `*Bytes`/`writeOpfsMirrorBytes` methods (adversarial-review.md Blocker 4
     * remediation) mirror the text methods against `bytesCache`, so reconciliation (Epic 3.2) and
     * the poller (Epic 5.1) can read/write `.md.stek` paranoid-mode content without ever routing
     * encrypted bytes through the `String`-typed methods.
     */
    interface CacheAccess {
        fun get(path: String): String?
        fun set(path: String, content: String)
        fun remove(path: String)
        fun getBytes(path: String): ByteArray?
        fun setBytes(path: String, data: ByteArray)
        fun removeBytes(path: String)

        /** The subset of cache keys (text or bytes) under a given OPFS path prefix. */
        fun keysUnder(opfsPath: String): Set<String>
        fun writeOpfsMirror(path: String, content: String)
        fun writeOpfsMirrorBytes(path: String, data: ByteArray)

        /**
         * Epic 1.7 (Task 1.7.1c): accessor for [path]'s currently in-flight OPFS-persisting write,
         * if any — `null` once the write has settled (or if [path] was never freshly written this
         * session). Phase 4's `scheduleHostWriteThrough` will `.await()` this before enqueueing
         * [path] into the host write-through queue, closing the crash window where a host push
         * could otherwise race ahead of the edit actually landing in OPFS.
         */
        fun opfsWriteDeferredFor(path: String): Deferred<Unit>?
    }

    /**
     * Task 2.1.1b: called from `PlatformFileSystem.pickDirectoryAsync()` immediately after the
     * picked directory has been imported into OPFS. Retains [dirHandle]/[opfsPath] in memory
     * (closing the gap identified in `research/architecture.md` §0, where the local `dirHandle`
     * previously went out of scope at the end of `pickDirectoryAsync()`), then best-effort
     * persists the handle to IndexedDB so a future session (Epic 2.2) can offer to resume it.
     *
     * Bug fix: this used to leave [hostDirHandle] retained but inert — the poller/observer were
     * never started and [hostAccessStateFlow] never left [HostAccessState.NotApplicable] — so a
     * freshly-imported graph had no live sync at all until the tab was reloaded (routing through
     * [reconnectHostDirectory]) or the user re-ran the connect flow from Settings. Now mirrors
     * [connectHostDirectory]'s success path so live sync starts immediately after the initial
     * import, same as every other path that attaches a handle.
     *
     * Bug fix: persists keyed by [dirName] — the graph actually being attached — not
     * [graphId]. This runs from `PlatformFileSystem.pickDirectoryAsync()` before the
     * caller has registered/switched to the new graph in `GraphManager`, so this instance's own
     * [graphId] still resolves to whichever graph it was constructed for; keying the envelope off
     * it there silently persisted the new handle under the wrong graph's id, and
     * [reconnectHostDirectory]/[requestHostDirectoryAccess] — both keyed by the *actual* active
     * graph id on lookup — would never find it again in a later session.
     */
    suspend fun attachFreshHandle(dirHandle: JsAny, opfsPath: String) {
        hostDirHandle = dirHandle
        hostGraphOpfsPath = opfsPath
        val dirName = opfsPath.substringAfterLast("/")
        reconnectGeneration++
        reconnectHandle = dirHandle to opfsPath
        reconnectGraphId = dirName
        persistHostHandle(dirName, dirName, dirHandle)
        scope.launch {
            val granted = requestStoragePersistence()
            logger.debug("storage.persist(): granted=$granted")
        }
        startHostDirectoryPolling()
        startHostChangeObserver(dirHandle)
        setHostAccessState(HostAccessState.Granted)
    }

    /**
     * Task 2.1.1c: wraps [graphId]/[dirName] in a [HostHandleEnvelope] and stores it in IndexedDB
     * (`stelekit-host-handles`, `idbOpenHandleDb`/`idbPutHandle`) keyed by [graphId]. A failure
     * anywhere in this path (DB open, serialization, put) is logged and swallowed — matching
     * `HostDirectoryInterop.kt`'s failure-tolerant `println("[SteleKit] ...")` convention — and
     * must never fail the directory pick itself, since [attachFreshHandle] has already retained
     * the real handle in memory regardless of whether persistence succeeds. The handle itself
     * (`_handle`) was not, until Epic 2.2, part of the persisted envelope — only its `graphId`/
     * `dirName`/`storedAtMillis` metadata was — a `FileSystemDirectoryHandle` is a
     * structured-clone-only opaque value with no meaningful JSON shape (see [HostHandleEnvelope]'s
     * doc comment). Epic 2.2 now also persists `_handle` itself, **alongside** (not replacing) the
     * JSON envelope — under a distinct key ([handleObjectKey]), so [HostDirectorySyncHandleRetentionTest]'s
     * already-landed contract (`idbGetHandle(db, graphId)` decodes as a [HostHandleEnvelope] JSON
     * string) is untouched. `FileSystemDirectoryHandle` is structured-clone-safe for real handles
     * (browsers implement this specially, unlike a plain function-bearing JS object); see
     * [lookupPersistedHandle]'s doc comment for why that matters for testability.
     */
    private suspend fun persistHostHandle(graphId: String, dirName: String, _handle: JsAny) {
        try {
            val db = idbOpenHandleDb()
            val envelope = HostHandleEnvelope(
                graphId = graphId,
                dirName = dirName,
                storedAtMillis = Clock.System.now().toEpochMilliseconds(),
            )
            val encoded = gitApiJson.encodeToString(envelope)
            idbPutHandle(db, graphId, encoded.toJsString())
            idbPutHandle(db, handleObjectKey(graphId), _handle)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logger.warn("persistHostHandle failed for graphId=$graphId: ${e.message}", e)
        }
    }

    // ── Epic 2.2 (Story 2.2.1/2.2.2): shared IndexedDB handle lookup ───────────────────────────

    /** Distinct IndexedDB key (same `handles` object store) for [graphId]'s real persisted handle
     * object — see [persistHostHandle]'s doc comment for why this is a separate key rather than
     * overwriting the envelope stored at the plain [graphId] key. */
    private fun handleObjectKey(graphId: String): String = "$graphId::handle"

    /** Returns null only for missing saved entries; unreadable links must stop boot, not detach. */
    private suspend fun defaultLookupPersistedHandle(graphId: String): Pair<JsAny, String>? {
        val db = idbOpenHandleDb()
        val envelopeRaw = idbGetHandle(db, graphId)
        val handle = idbGetHandle(db, handleObjectKey(graphId))
        return if (envelopeRaw == null || handle == null) {
            null
        } else {
            val envelope = gitApiJson.decodeFromString<HostHandleEnvelope>(jsAnyToUtf8String(envelopeRaw))
            handle to "$HOME_DIR/${envelope.dirName}"
        }
    }

    /**
     * Task 2.2.1a/2.2.2a (testability seam): overridable in tests, mirroring [onHostConflict]'s
     * settable-`var` pattern. Defaults to [defaultLookupPersistedHandle] (real IndexedDB). Real
     * `FileSystemDirectoryHandle` instances are structured-clone-safe (browsers implement this
     * specially for `FileSystemHandle`), but the lightweight fake handle objects this project's
     * tests use elsewhere (e.g. `HostDirectoryInteropTest.kt`'s `fakeHandleWithPermissionResult`,
     * which carries `queryPermission`/`requestPermission` function-valued own properties) fail
     * IndexedDB's structured clone algorithm outright — so `HostDirectorySyncSessionResumeTest.kt`
     * overrides this field directly with a fake in-memory lookup instead of routing such a handle
     * through a real IndexedDB round trip.
     */
    internal var lookupPersistedHandle: suspend (graphId: String) -> Pair<JsAny, String>? =
        { graphId -> defaultLookupPersistedHandle(graphId) }

    // ── Epic 3.1 (Story 3.1.1): connectHostDirectory — reconcile, never import ────────────────
    /**
     * Task 3.1.1a: entry point for enabling live sync on an **already-populated** graph — the
     * Critical Finding's remediation. Calls [showDirectoryPicker] then [runHostReconciliation]
     * (Epic 3.2) — **never** `PlatformFileSystem.importUserDirToCache`, which is the unconditional
     * overwrite-only import path reserved for brand-new graphs via `pickDirectoryAsync()`. Only on
     * success is [hostDirHandle]/[hostGraphOpfsPath] set and persisted (reusing [attachFreshHandle]'s
     * [persistHostHandle] step) — a failure anywhere in this sequence (picker cancelled/denied,
     * reconciliation throwing mid-walk) leaves the handle unset and returns
     * [HostAccessState.NotApplicable], so no partial reconciliation is ever treated as complete
     * (design/ux.md Surface 8's error-state contract).
     *
     * Epic 2.2/2.4: also mirrors the outcome into [hostAccessStateFlow] (so `FolderSyncStatusBadge`
     * reflects a manual connect the same way it reflects [reconnectHostDirectory]/
     * [requestHostDirectoryAccess]) and, on success only, fires [requestStoragePersistence] as a
     * best-effort, fire-and-forget call — logged, never awaited inline, never blocking this
     * function's return.
     */
    suspend fun connectHostDirectory(existingOpfsPath: String): HostAccessState {
        // runHostReconciliation now sets hostGraphOpfsPath unconditionally as soon as it starts
        // (see its own doc comment) so hostWritePending is keyed correctly even when this function
        // hasn't set the field yet. Snapshot the prior value so a failure below can restore it
        // exactly, rather than blindly nulling it out and clobbering an already-connected graph's
        // field if this call is, e.g., a failed reconnect attempt to a different path.
        val priorOpfsPath = hostGraphOpfsPath
        val result = try {
            val dirHandle = showDirectoryPicker()
            runHostReconciliation(dirHandle, existingOpfsPath)
            hostDirHandle = dirHandle
            hostGraphOpfsPath = existingOpfsPath
            reconnectGeneration++
            reconnectHandle = dirHandle to existingOpfsPath
            reconnectGraphId = graphId.value
            val dirName = existingOpfsPath.substringAfterLast("/")
            persistHostHandle(graphId.value, dirName, dirHandle)
            scope.launch {
                val granted = requestStoragePersistence()
                logger.debug("storage.persist(): granted=$granted")
            }
            // Epic 5.1/5.2: start the poller + (browser-permitting) the FileSystemObserver fast
            // path now that the handle is retained — mirrors reconnectHostDirectory's wiring below.
            startHostDirectoryPolling()
            startHostChangeObserver(dirHandle)
            HostAccessState.Granted
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logger.warn("connectHostDirectory failed for '$existingOpfsPath': ${e.message}", e)
            // Restore the pre-call value (see comment above) so this function's "failure leaves
            // nothing changed" contract still holds.
            hostGraphOpfsPath = priorOpfsPath
            HostAccessState.NotApplicable
        }
        setHostAccessState(result)
        return result
    }

    // ── Epic 4.1 (Task 4.1.2a): unlinkHostDirectory — detach, keep the instance alive ────────────
    /**
     * Detaches the currently-linked host directory while leaving this graph's OPFS content
     * completely untouched — the inverse of [connectHostDirectory]'s "attach a mirror," not a
     * relocate. Stops the poll loop, disconnects any live `FileSystemObserver`, clears the
     * in-memory [hostDirHandle]/[hostGraphOpfsPath], drops the now-unreachable write-through queue
     * (nothing left to push to), deletes this graph's two persisted IndexedDB entries
     * ([persistHostHandle]'s envelope key and [handleObjectKey]'s real-handle key), and transitions
     * [hostAccessStateFlow] to [HostAccessState.Unlinked].
     *
     * Deliberately **not** a resurrection of the retired `disconnectForGraphSwitch()` field-by-field
     * reset (see the comment block below [connectHostDirectory] for why that pattern was retired) —
     * this is a distinct, explicit, user-invoked transition on a still-live instance that keeps
     * running afterward (unlike [close], which tears the whole instance down for a graph switch).
     *
     * The IndexedDB delete is what actually prevents a *future session's* `reconnectHostDirectory`
     * silent-resume path from resurrecting this link: with no envelope/handle persisted,
     * [lookupPersistedHandle] finds nothing and resume leaves [hostAccessStateFlow] at its inert
     * default rather than re-attaching the detached folder (Story 4.1.2's second acceptance
     * criterion). A failure deleting the IndexedDB entry is logged and does not fail this call
     * (matches [persistHostHandle]'s established best-effort convention for this same object
     * store) — the in-memory state always clears and [hostAccessStateFlow] always transitions to
     * [HostAccessState.Unlinked] regardless, since a user who clicked "Unlink" must see the graph
     * detached even if the browser's IndexedDB write momentarily fails.
     */
    suspend fun unlinkHostDirectory(): Either<DomainError.StorageError, Unit> {
        reconnectGeneration++
        reconnectHandle = null
        reconnectGraphId = null
        stopHostDirectoryPolling()
        hostChangeObserver?.let { disconnectObserver(it) }
        hostChangeObserver = null
        observerConfirmedActive = false

        hostDirHandle = null
        hostGraphOpfsPath = null
        hostWritePending.clear()
        updatePendingCount()
        _hostWriteStuckFlow.value = false

        try {
            val db = idbOpenHandleDb()
            idbDeleteHandle(db, graphId.value)
            idbDeleteHandle(db, handleObjectKey(graphId.value))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logger.warn("unlinkHostDirectory: IndexedDB delete failed for graphId=${graphId.value}: ${e.message}", e)
        }

        setHostAccessState(HostAccessState.Unlinked)
        return Unit.right()
    }

    // Epic 1.1 (Story 1.1.2, Task 1.1.2a): the former `disconnectForGraphSwitch()` field-by-field
    // reset (stop poller/observer, null hostDirHandle/hostGraphOpfsPath, clear the repo-relative
    // write queues) is retired — a graph switch now discards this whole instance via [close]
    // instead of resetting it in place, so every one of those fields (including the cross-graph
    // write-queue corruption this method used to guard against — see PR #293 round 2) is
    // automatically gone with the instance. `PlatformFileSystem.switchActiveGraph` (Task 1.1.2b)
    // calls `close()` then constructs a brand-new `HostDirectorySync` for the newly-active graph.

    // ── Epic 2.2 (Story 2.2.1): reconnectHostDirectory — silent resume, always reconciling ────
    /**
     * Task 2.2.1a: session-resume entry point, called once from `Main.kt`'s startup sequence right
     * after `PlatformFileSystem.preload`. Looks up [graphId]'s persisted handle via
     * [lookupPersistedHandle]; if nothing was ever persisted, resolves to
     * [HostAccessState.NotApplicable] without touching the browser's permission APIs at all
     * (matches today's no-host-directory behavior exactly). Otherwise queries (never *requests* —
     * this runs with no user gesture) the browser's current permission for the handle:
     * - `"granted"`: sets [hostDirHandle]/[hostGraphOpfsPath], **launches**
     *   [runHostReconciliation] non-blocking (`scope.launch` — Story 2.2.1's Blocker 3/pre-mortem
     *   P1 #1 remediation, see [runHostReconciliation]'s own doc comment), fires
     *   [requestStoragePersistence] fire-and-forget (Epic 2.4), and resolves to
     *   [HostAccessState.Granted] immediately, **without** waiting on either launched coroutine —
     *   zero added startup latency, zero UI interruption.
     * - `"prompt"` / `"denied"`: resolves to [HostAccessState.PromptNeeded]/[HostAccessState.Denied]
     *   without setting [hostDirHandle] and without calling [runHostReconciliation] — there is no
     *   handle attached yet, so nothing to reconcile against.
     *
     * Every branch mirrors its result into [hostAccessStateFlow] before returning.
     */
    suspend fun reconnectHostDirectory(
        graphId: String,
        reportStage: (HostReconnectStage) -> Unit = {},
        permissionTimeoutMs: Long = 3_000,
    ): HostAccessState {
        val generation = ++reconnectGeneration
        reconnectHandle = null
        reconnectGraphId = null
        hostDirHandle = null
        hostGraphOpfsPath = null
        reportStage(HostReconnectStage.SavedHandleLookup)
        val found = lookupPersistedHandle(graphId)
        currentCoroutineContext().ensureActive()
        if (generation != reconnectGeneration) return hostAccessStateFlow.value
        if (found == null) {
            reconnectHandle = null
            reconnectGraphId = null
            setHostAccessState(HostAccessState.NotApplicable)
            return HostAccessState.NotApplicable
        }
        val (handle, opfsPath) = found
        reconnectHandle = found
        reconnectGraphId = graphId
        reportStage(HostReconnectStage.FolderPermissionCheck)
        // A restored native handle's queryPermission promise can remain pending indefinitely.
        val permission = permissionProbe(handle, permissionTimeoutMs)
        currentCoroutineContext().ensureActive()
        if (generation != reconnectGeneration) return hostAccessStateFlow.value
        val result = if (permission == "granted") {
            hostDirHandle = handle
            hostGraphOpfsPath = opfsPath
            scope.launch { runHostReconciliation(handle, opfsPath) }
            scope.launch {
                val granted = requestStoragePersistence()
                logger.debug("storage.persist(): granted=$granted")
            }
            // Epic 5.1/5.2: same wiring as connectHostDirectory — launched non-blocking
            // (startHostChangeObserver is suspend) so session-resume startup latency/UI
            // interruption stays zero, matching this branch's existing "never wait on a
            // launched coroutine" doc comment above.
            startHostDirectoryPolling()
            scope.launch { startHostChangeObserver(handle) }
            HostAccessState.Granted
        } else {
            mapPermissionResultToAccessState(permission)
        }
        setHostAccessState(result)
        return result
    }

    /**
     * [reconnectHostDirectory] that never blocks the caller. An unreadable link or a hang past
     * [timeoutMs] ends in [HostAccessState.PromptNeeded] (the "Reconnect folder" badge) and leaves the
     * saved link untouched; at boot a throw would stop startup, and on a graph switch it would stop the
     * graph-registry collector. The state is published because the UI's flow outlives this instance
     * and may still hold the previous graph's state.
     */
    suspend fun reconnectOrPrompt(
        graphId: String,
        timeoutMs: Long = 30_000,
        reportStage: (HostReconnectStage) -> Unit = {},
    ): HostAccessState = try {
        withTimeout(timeoutMs) { reconnectHostDirectory(graphId, reportStage) }
    } catch (e: TimeoutCancellationException) {
        promptAfterFailedReconnect(graphId, e)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        promptAfterFailedReconnect(graphId, e)
    }

    private fun promptAfterFailedReconnect(graphId: String, cause: Throwable): HostAccessState {
        logger.warn("Linked folder reconnect failed for graphId=$graphId: ${cause.message}", cause)
        // The user may have connected by hand while this attempt hung.
        val state = if (hostDirHandle != null) HostAccessState.Granted else HostAccessState.PromptNeeded
        setHostAccessState(state)
        return state
    }

    // ── Epic 2.2 (Story 2.2.2): requestHostDirectoryAccess — one-click resume path ────────────
    /**
     * Task 2.2.2a: one-click resume, called from a real UI click handler only —
     * `requestPermission()` requires transient user activation (`research/pitfalls.md` §1.4); a
     * call made outside a click/tap event handler's synchronous call stack silently no-ops or
     * rejects depending on the browser. Re-fetches [graphId]'s persisted handle via
     * [lookupPersistedHandle] (independent of whatever [reconnectHostDirectory] cached earlier this
     * session), then calls [requestHandlePermission] (the *requesting*, prompt-showing variant —
     * distinct from [reconnectHostDirectory]'s silent `queryHandlePermission`):
     * - `"granted"`: sets [hostDirHandle]/[hostGraphOpfsPath], launches [runHostReconciliation]
     *   and [requestStoragePersistence] non-blocking (same wiring as [reconnectHostDirectory]'s
     *   granted branch — a click-triggered resume must reconcile too, otherwise files added on
     *   host disk while permission was `"prompt"` stay invisible forever), resolves to
     *   [HostAccessState.Granted].
     * - anything else (`"denied"`, or a thrown/caught interop failure, which
     *   [requestHandlePermission] itself already normalizes to `"denied"`): resolves to
     *   [HostAccessState.Denied] — **no retry loop**; the user must click again to re-attempt.
     */
    internal var permissionProbe: suspend (JsAny, Long) -> String = { handle, timeoutMs ->
        // Native promises settle on the browser event loop, not a caller's virtual test clock.
        withContext(Dispatchers.Default) {
            withTimeoutOrNull(timeoutMs) { queryHandlePermission(handle) } ?: "prompt"
        }
    }

    internal var recoveryPermissionAwait: suspend (Promise<JsString>, Long) -> String = { permission, timeoutMs ->
        withContext(Dispatchers.Default) {
            withTimeoutOrNull(timeoutMs) { jsAnyToUtf8String(permission.await<JsString>()) } ?: "prompt"
        }
    }

    internal class HostAccessRequest internal constructor(
        internal val owner: HostDirectorySync,
        internal val handle: JsAny,
        internal val path: String,
        internal val generation: Int,
        internal val permission: Promise<JsString>,
    )

    internal fun beginHostDirectoryAccessRequest(expectedGraphId: String? = reconnectGraphId): HostAccessRequest? {
        if (expectedGraphId == null || expectedGraphId != reconnectGraphId) return null
        val (handle, path) = reconnectHandle ?: return null
        val generation = ++reconnectGeneration
        // Invoke the browser API in the click stack, before any coroutine or IndexedDB await.
        return HostAccessRequest(this, handle, path, generation, beginHandlePermissionRequest(handle))
    }

    internal suspend fun completeHostDirectoryAccessRequest(request: HostAccessRequest): HostAccessState {
        if (request.owner !== this || request.generation != reconnectGeneration) return HostAccessState.PromptNeeded
        val result = recoveryPermissionAwait(request.permission, 30_000)
        currentCoroutineContext().ensureActive()
        if (request.owner !== this || request.generation != reconnectGeneration) return HostAccessState.PromptNeeded
        reconnectGeneration++
        if (result != "granted") {
            val state = mapPermissionResultToAccessState(result)
            setHostAccessState(state)
            return state
        }
        val handle = request.handle
        val path = request.path
        hostDirHandle = handle
        hostGraphOpfsPath = path
        setHostAccessState(HostAccessState.Granted)
        scope.launch { runHostReconciliation(handle, path) }
        startHostDirectoryPolling()
        scope.launch { startHostChangeObserver(handle) }
        return HostAccessState.Granted
    }

    suspend fun requestHostDirectoryAccess(graphId: String): HostAccessState {
        val found = try {
            lookupPersistedHandle(graphId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Unreadable is not "unlinked": keep the state so the button stays for another try.
            logger.warn("Linked folder lookup failed for graphId=$graphId: ${e.message}", e)
            return hostAccessStateFlow.value
        }
        if (found == null) {
            setHostAccessState(HostAccessState.NotApplicable)
            return HostAccessState.NotApplicable
        }
        val (handle, opfsPath) = found
        // Bug fix (code-review repair loop): route non-"granted" results through the same
        // mapPermissionResultToAccessState helper reconnectHostDirectory (above) and
        // handleFlushFailure (below) already use, instead of a bespoke inline `else -> Denied`
        // that silently dropped the "prompt" case — requestHandlePermission (the prompting
        // variant used here) can itself return "prompt" in edge cases per its own doc comment, and
        // a user in that state should see PromptNeeded (try again), not Denied.
        val permission = requestHandlePermission(handle)
        val result = if (permission == "granted") {
            hostDirHandle = handle
            hostGraphOpfsPath = opfsPath
            // Bug fix: mirror reconnectHostDirectory's granted branch — without this, a user who
            // clicks "Reconnect folder" gets HostAccessState.Granted but the OPFS cache is never
            // reconciled against the host directory, so files added on disk since the last granted
            // session (e.g. after a tab restart reset permission to "prompt") stay invisible.
            scope.launch { runHostReconciliation(handle, opfsPath) }
            scope.launch {
                val granted = requestStoragePersistence()
                logger.debug("storage.persist(): granted=$granted")
            }
            startHostDirectoryPolling()
            scope.launch { startHostChangeObserver(handle) }
            HostAccessState.Granted
        } else {
            mapPermissionResultToAccessState(permission)
        }
        setHostAccessState(result)
        return result
    }

    // ── Epic 3.2 (Stories 3.2.1, 3.2.2): reconciliation walk, classification, dispatch ────────
    /**
     * Task 3.2.1a/b, 3.2.2a/b/c: walks [dirHandle] recursively (mirroring
     * `PlatformFileSystem.importUserDirToCache`'s traversal shape — reused by reference, not
     * duplicated, since [HostDirectorySync] doesn't own that function), classifies every path
     * present on either side via [classifyReconciliation]/[classifyReconciliationBytes], and
     * dispatches each [ReconciliationOutcome] to its documented action:
     * - [ReconciliationOutcome.Identical] — no-op.
     * - [ReconciliationOutcome.HostChangedConflict] — invokes [onHostConflict] (text paths only;
     *   see the `.md.stek` branch's doc note for why paranoid-mode conflicts are count-only here).
     * - [ReconciliationOutcome.HostOnlyNew] — imports via [CacheAccess], bytes-aware for `.md.stek`
     *   paths (adversarial-review.md Blocker 4).
     * - [ReconciliationOutcome.BrowserOnlyNeedsPush] — enqueues [hostWritePending] directly
     *   (Epic 4.1's flush loop will drain it once implemented).
     *
     * Paths present in [CacheAccess] but never visited by the host walk (Task 3.2.1b) are
     * classified as [ReconciliationOutcome.BrowserOnlyNeedsPush] against a `null` host side.
     *
     * **Story 3.4.1 (mtime/size pre-filter)**: before reading a visited file's content, the walk
     * first compares `fileLastModified`/`fileSize` (from the file's already-cheap `getFile()`
     * metadata — [getOpfsFile]) against [hostModTimes]/[hostFileSizes]'s baseline for that path.
     * A match short-circuits straight to [ReconciliationOutcome.Identical] — no `.text()`/
     * `.arrayBuffer()` content read, no [classifyReconciliation]/[classifyReconciliationBytes]
     * call. No baseline entry (first-ever reconciliation for a path) is always treated as "must
     * read," never as "unchanged." [hostModTimes]/[hostFileSizes] are updated for every visited
     * path regardless of which branch ran, so the baseline stays current for the next pass (and
     * for the future poller, Epic 5.1, which shares these same fields).
     *
     * **Story 3.4.2 (calling convention)**: this function is a plain `suspend fun` with no
     * assumption that its caller awaits it synchronously. It **must be launched via
     * `scope.launch`** (non-blocking) when called from `reconnectHostDirectory`'s silent-resume
     * path — session-resume must never block app startup on a full reconciliation walk.
     * [connectHostDirectory]'s one-time opt-in flow remains awaited/blocking, since its progress
     * UI (Surface 8) is designed for exactly that wait.
     *
     * Returns a [ReconciliationSummary] tallying every classification, also stashed in
     * [lastReconciliationSummary] for UI wiring that runs after [connectHostDirectory] resolves.
     */
    /**
     * `true` only for plaintext `.md` pages — `.md.stek` (paranoid mode, its own branch) and
     * everything else (images/assets) must round-trip as raw bytes, not decoded as UTF-8 text.
     * Single source of truth after both call sites independently re-implemented (and drifted on)
     * this check.
     */
    private fun isMarkdownPagePath(path: String): Boolean = path.endsWith(".md")

    suspend fun runHostReconciliation(dirHandle: JsAny, opfsPath: String): ReconciliationSummary {
        // Bug fix: the BrowserOnlyNeedsPush branch below calls scheduleHostWriteThrough(path, ...),
        // which keys hostWritePending by repoRelativePath(path) — a strip against the *field*
        // hostGraphOpfsPath, not this function's local opfsPath parameter. reconnectHostDirectory/
        // requestHostDirectoryAccess already set the field before launching this function, so this
        // was masked there, but connectHostDirectory's blocking flow deliberately calls this
        // function *before* setting the field (so a mid-walk failure leaves it untouched — see that
        // function's own doc comment) and this function is also called directly by tests with no
        // field set at all. Set it here unconditionally so hostWritePending's keys are always
        // correctly stripped regardless of caller; connectHostDirectory's catch block below resets
        // it back to null on failure to preserve its existing "leaves nothing changed" contract.
        hostGraphOpfsPath = opfsPath
        var identicalCount = 0
        var hostChangedConflictCount = 0
        var hostOnlyNewCount = 0
        var browserOnlyNeedsPushCount = 0
        val hostVisitedPaths = mutableSetOf<String>()

        // Task 3.4.1a: a path's cheap metadata matches a known-good baseline iff both mtime and
        // size are present and unchanged — mirrors FileRegistry.detectChanges's mtime-first idiom.
        fun matchesBaseline(path: String, mtime: Long, size: Long): Boolean {
            val knownMtime = hostModTimes[path]
            val knownSize = hostFileSizes[path]
            return knownMtime != null && knownSize != null && knownMtime == mtime && knownSize == size
        }

        suspend fun walk(handle: JsAny, currentPath: String) {
            for (entry in listOpfsEntries(handle)) {
                val name = getEntryName(entry)
                if (isIgnoredHostEntryName(name)) continue
                val path = "$currentPath/$name"
                when {
                    isFileEntry(entry) && path.endsWith(".md.stek") -> {
                        hostVisitedPaths += path
                        val file = getOpfsFile(entry)
                        val mtime = fileLastModified(file)
                        val size = fileSize(file)
                        if (matchesBaseline(path, mtime, size)) {
                            identicalCount++
                        } else {
                            val hostBytes = readOpfsFileAsBytes(entry)
                            if (hostBytes == null) {
                                logger.warn("runHostReconciliation: failed to read '$path' from host, skipping")
                            } else {
                                val cacheBytes = cacheAccess.getBytes(path)
                                when (classifyReconciliationBytes(hostBytes, cacheBytes)) {
                                    ReconciliationOutcome.Identical -> identicalCount++
                                    ReconciliationOutcome.HostChangedConflict -> {
                                        hostChangedConflictCount++
                                        // Deliberately does NOT call onHostConflict here: that callback
                                        // is String-typed (GraphLoader.emitExternalFileChange takes
                                        // plaintext markdown), and decoding paranoid-mode ciphertext to
                                        // a String to satisfy that signature is exactly what
                                        // adversarial-review.md Blocker 4 forbids. Counted in the
                                        // summary; a bytes-aware conflict surface is out of this
                                        // dispatch's scope (Epic 3.1-3.3).
                                    }
                                    ReconciliationOutcome.HostOnlyNew -> {
                                        hostOnlyNewCount++
                                        cacheAccess.setBytes(path, hostBytes)
                                        cacheAccess.writeOpfsMirrorBytes(path, hostBytes)
                                        // Task 7.1.2a: log-only stale-rename-duplicate check — see
                                        // logPossibleStaleRenameDuplicate's doc comment.
                                        logPossibleStaleRenameDuplicate(path, opfsPath) { otherPath ->
                                            cacheAccess.getBytes(otherPath)?.contentEquals(hostBytes) == true
                                        }
                                        onHostBytesConflict(GraphRootedPath.of(path, opfsPath), hostBytes)
                                    }
                                    ReconciliationOutcome.BrowserOnlyNeedsPush -> {
                                        // Unreachable: hostBytes is non-null in this branch (the walk
                                        // only visits paths that exist on the host), so
                                        // classifyReconciliationBytes can never return this variant
                                        // here. Kept for `when` exhaustiveness (type-driven design —
                                        // a future ReconciliationOutcome variant fails the build here).
                                    }
                                }
                            }
                        }
                        hostModTimes[path] = mtime
                        hostFileSizes[path] = size
                    }
                    isFileEntry(entry) && isMarkdownPagePath(path) -> {
                        hostVisitedPaths += path
                        val file = getOpfsFile(entry)
                        val mtime = fileLastModified(file)
                        val size = fileSize(file)
                        if (matchesBaseline(path, mtime, size)) {
                            identicalCount++
                        } else {
                            val hostContent = readOpfsFile(entry)
                            if (hostContent == null) {
                                logger.warn("runHostReconciliation: failed to read '$path' from host, skipping")
                            } else {
                                val cacheContent = cacheAccess.get(path)
                                when (classifyReconciliation(hostContent, cacheContent)) {
                                    ReconciliationOutcome.Identical -> identicalCount++
                                    ReconciliationOutcome.HostChangedConflict -> {
                                        hostChangedConflictCount++
                                        // Pass the full OPFS path (not stripped of opfsPath) — GraphLoader's
                                        // journal detection matches on the "/journals/" substring, which a
                                        // graph-root-relative path (e.g. "journals/foo.md") lacks. This must
                                        // stay consistent with the "$graphPath/journals/..." form every other
                                        // load path already uses.
                                        onHostConflict(GraphRootedPath.of(path, opfsPath), hostContent)
                                    }
                                    ReconciliationOutcome.HostOnlyNew -> {
                                        hostOnlyNewCount++
                                        cacheAccess.set(path, hostContent)
                                        cacheAccess.writeOpfsMirror(path, hostContent)
                                        // A host-only file is new to the app's DB too — without this
                                        // call the cache/OPFS mirror gets the content but the DB/UI
                                        // never learns about it, so it silently doesn't appear until
                                        // some other write touches the same page.
                                        onHostConflict(GraphRootedPath.of(path, opfsPath), hostContent)
                                        // Task 7.1.2a: log-only stale-rename-duplicate check — see
                                        // logPossibleStaleRenameDuplicate's doc comment.
                                        logPossibleStaleRenameDuplicate(path, opfsPath) { otherPath ->
                                            cacheAccess.get(otherPath) == hostContent
                                        }
                                    }
                                    ReconciliationOutcome.BrowserOnlyNeedsPush -> {
                                        // Unreachable here — see the `.md.stek` branch's identical note.
                                    }
                                }
                            }
                        }
                        hostModTimes[path] = mtime
                        hostFileSizes[path] = size
                    }
                    // Non-page file (image/asset/config) — mirror bytes without routing through
                    // the page-conflict pipeline; decoding binary as UTF-8 here previously threw
                    // in Validation.validateString once a PNG made it this far.
                    isFileEntry(entry) -> {
                        hostVisitedPaths += path
                        val file = getOpfsFile(entry)
                        val mtime = fileLastModified(file)
                        val size = fileSize(file)
                        if (!matchesBaseline(path, mtime, size)) {
                            val hostBytes = readOpfsFileAsBytes(entry)
                            if (hostBytes == null) {
                                logger.warn("runHostReconciliation: failed to read '$path' from host, skipping")
                            } else {
                                cacheAccess.setBytes(path, hostBytes)
                                cacheAccess.writeOpfsMirrorBytes(path, hostBytes)
                            }
                        }
                        hostModTimes[path] = mtime
                        hostFileSizes[path] = size
                    }
                    isDirectoryEntry(entry) -> walk(entry, path)
                }
            }
        }

        walk(dirHandle, opfsPath)

        // Task 3.2.1b: paths known to CacheAccess but never visited by the host walk above.
        for (path in cacheAccess.keysUnder(opfsPath)) {
            if (path in hostVisitedPaths) continue
            val cacheBytes = cacheAccess.getBytes(path)
            val cacheContent = if (cacheBytes == null) cacheAccess.get(path) else null
            val outcome = if (cacheBytes != null) {
                classifyReconciliationBytes(null, cacheBytes)
            } else {
                classifyReconciliation(null, cacheContent)
            }
            if (outcome == ReconciliationOutcome.BrowserOnlyNeedsPush) {
                browserOnlyNeedsPushCount++
                // Bug fix: this used to only mutate `hostWritePending`/bump the pending count
                // directly, without ever driving a flush — nothing else scans `hostWritePending`
                // on its own, so these entries sat forever showing "N changes syncing to <dir>"
                // in the sidebar badge with no way to actually drain (see
                // FolderSyncStatusBadge.kt's doc comment for that copy). Route through
                // scheduleHostWriteThrough so the same enqueue+flush loop every other write uses
                // actually pushes this content to the host directory and dequeues on success.
                val payload = if (cacheBytes != null) HostWritePayload.Bytes(cacheBytes) else HostWritePayload.Text(cacheContent ?: "")
                scheduleHostWriteThrough(path, payload)
            }
        }

        val summary = ReconciliationSummary(
            identical = identicalCount,
            hostChangedConflict = hostChangedConflictCount,
            hostOnlyNew = hostOnlyNewCount,
            browserOnlyNeedsPush = browserOnlyNeedsPushCount,
        )
        lastReconciliationSummary = summary
        logger.info(
            "reconciliation: ${summary.identical} identical, ${summary.hostChangedConflict} conflict, " +
                "${summary.hostOnlyNew} host-only, ${summary.browserOnlyNeedsPush} browser-only",
        )
        return summary
    }

    // ── Epic 5.1 (Story 5.1.1/5.1.2): HostDirectoryPoller — the async source satisfying ────────
    // FileRegistry/GraphFileWatcher's existing synchronous getLastModifiedTime/listFilesWithModTimes
    // contract. This is the single load-bearing architectural decision of Phase 5
    // (research/architecture.md §1.1/§4).
    /**
     * Walks [dirHandle] recursively (mirroring [runHostReconciliation]'s traversal/pre-filter
     * shape, Story 3.4.1) and refreshes [hostModTimes]/[hostFileSizes] — and, for changed files,
     * [cacheAccess]'s content — for every visited path. Unlike [runHostReconciliation], this
     * function does not classify against [cacheAccess] or dispatch
     * [ReconciliationOutcome]/[onHostConflict]/[hostWritePending]; its only job is keeping the
     * synchronous view [PlatformFileSystem.getLastModifiedTime]/`listFilesWithModTimes` (via
     * [listFilesWithModTimes] below) and `readFile` (via [cacheAccess]) already consume current,
     * so `FileRegistry.detectChanges`'s existing, unmodified polling logic sees real data.
     *
     * Shared by three independent callers: the timer loop ([startHostDirectoryPolling]), the
     * `FileSystemObserver` fast path ([handleObserverRecords]), and the visibility-regain
     * immediate recheck (Epic 5.3, this class's [init] block) — none of them assume the others
     * ran, so a redundant back-to-back call is always safe (idempotent given an unchanged host
     * tree, per the mtime/size pre-filter below).
     *
     * **Pre-filter (mirrors Story 3.4.1)**: per visited file, cheap `File.lastModified`/`size`
     * metadata (already-fetched via [getOpfsFile] — no extra call) is compared against
     * [hostModTimes]/[hostFileSizes]'s baseline for that path. A match short-circuits with no
     * content read at all. A mismatch reads content and branches on `path.endsWith(".md.stek")`
     * exactly as [runHostReconciliation]'s walk does (Task 5.1.1b, adversarial-review.md Blocker
     * 4): bytes via `arrayBuffer()` + [cacheAccess.setBytes] for paranoid-mode paths, text via
     * `.text()` + [cacheAccess.set] otherwise — encrypted content is never decoded as UTF-8.
     * [hostModTimes]/[hostFileSizes] are always refreshed for every visited path regardless of
     * which branch ran, so the next tick's pre-filter stays accurate.
     *
     * **Own-write suppression (Task 5.1.1c)**: a path currently in [hostWriteInFlight] (Epic
     * 4.1 — a concurrent [flushHostWrite] already owns that path) is skipped entirely this tick —
     * neither its baseline nor its cache entry is touched — so the poller never races a
     * concurrent host write and misclassifies the app's own in-progress write as an external
     * change. The skip is recorded in [hostWriteSuppressedDuringFlush]; whichever of
     * [scheduleHostWriteThrough] or [retryStuckHostWrites] owns the in-flight flush re-polls the
     * path (via [repollIfSuppressedDuringFlush]) once it clears [hostWriteInFlight], so a genuine
     * external edit that lands during the suppression window is picked up on the very next tick
     * instead of being silently lost until some unrelated future change to the same path happens
     * to retrigger it.
     *
     * Returns `true` iff any visited path's mtime/size differed from its known baseline (i.e. its
     * cache entry was refreshed) — a signal [ChangeDetectionScheduler] uses to decide whether a
     * Signal/Resume-triggered rescan needs a bounded follow-up burst (see [scheduler]'s doc
     * comment). A path skipped via the own-write-suppression guard does not count as a change
     * here — it isn't a discovery gap the follow-up-burst mechanism needs to chase; the write
     * that's suppressing it already knows to re-poll via [repollIfSuppressedDuringFlush].
     */
    suspend fun pollHostDirectoryOnce(dirHandle: JsAny, opfsPath: String): Boolean {
        var anyChanged = false

        suspend fun visit(entry: JsAny, path: String) {
            val repoRelative = path.removePrefix("$opfsPath/")
            if (repoRelative in hostWriteInFlight) {
                hostWriteSuppressedDuringFlush += repoRelative
                return
            }

            val file = getOpfsFile(entry)
            val mtime = fileLastModified(file)
            val size = fileSize(file)
            val unchanged = hostModTimes[path] == mtime && hostFileSizes[path] == size
            if (!unchanged) {
                anyChanged = true
                // Only plain ".md" pages are page content — ".md.stek" and everything else
                // (images/assets/config) round-trip as raw bytes, mirroring runHostReconciliation's
                // walk above. Decoding a binary file (e.g. a PNG) as UTF-8 text here doesn't crash
                // (this function never dispatches onHostConflict), but silently corrupts it via
                // lossy String round-tripping.
                if (isMarkdownPagePath(path)) {
                    val content = readOpfsFile(entry)
                    if (content != null) cacheAccess.set(path, content)
                } else {
                    val bytes = readOpfsFileAsBytes(entry)
                    if (bytes != null) cacheAccess.setBytes(path, bytes)
                }
            }
            hostModTimes[path] = mtime
            hostFileSizes[path] = size
        }

        suspend fun walk(handle: JsAny, currentPath: String) {
            for (entry in listOpfsEntries(handle)) {
                val name = getEntryName(entry)
                if (isIgnoredHostEntryName(name)) continue
                val path = "$currentPath/$name"
                when {
                    isFileEntry(entry) -> visit(entry, path)
                    isDirectoryEntry(entry) -> walk(entry, path)
                }
            }
        }

        walk(dirHandle, opfsPath)
        return anyChanged
    }

    /**
     * Task 5.2.1b: single-pass, non-per-file-call implementation backing
     * [PlatformFileSystem.listFilesWithModTimes] — a plain [hostModTimes] map iteration rather
     * than N synchronous [PlatformFileSystem.getLastModifiedTime] calls (mirrors why JVM already
     * overrides this same [FileSystem] method, `FileSystem.kt:28-29`'s KDoc). Returns direct
     * (non-nested) children of [path] only, name paired with mod time. Returns `emptyList()` when
     * no host directory is connected ([hostDirHandle] `null`) — [PlatformFileSystem]'s override
     * falls through to the interface default in that case.
     */
    internal fun listFilesWithModTimes(path: String): List<Pair<String, Long>> {
        if (hostDirHandle == null) return emptyList()
        return hostModTimes.entries
            .filter { it.key.startsWith("$path/") && !it.key.removePrefix("$path/").contains('/') }
            .map { it.key.removePrefix("$path/") to it.value }
    }

    // ── Epic 4.1-4.4: write-through queue, coalescing flush scheduler, failure surfacing ──────

    /** Repo-relative key derivation matching [runHostReconciliation]'s existing convention. */
    /**
     * Bug fix: returns `null` (rather than the unchanged absolute [path]) when [hostGraphOpfsPath]
     * is unset or doesn't match — an absolute path treated as repo-relative produces a leading `/`
     * that [resolveHostEntry]'s `split("/")` turns into an empty first segment, and
     * `getDirectoryHandle(dir, "", create)` fails every time with "Name is not allowed" — this
     * exact error was observed live in production, confirming the mechanism. Worse,
     * [scheduleHostWriteThrough] used to cache that broken value as the permanent
     * [hostWritePending]/[hostWriteInFlight] key for the path, so one call that hit a
     * [hostGraphOpfsPath] mismatch poisoned that page's sync forever, deterministically failing on
     * every retry for the rest of the session even after [hostGraphOpfsPath] was correct again.
     * (What specifically caused [hostGraphOpfsPath] to mismatch in the observed incident — every
     * known assignment site sets it synchronously before returning, and the failing write happened
     * well after `reconnectHostDirectory` had already completed — is not confirmed; this fix
     * removes the failure mode regardless of its trigger.)
     */
    private fun repoRelativePath(path: String): String? {
        val opfsPath = hostGraphOpfsPath ?: return null
        return if (path.startsWith("$opfsPath/")) path.removePrefix("$opfsPath/") else null
    }

    private fun dirtyOpFor(payload: HostWritePayload): DirtyOp =
        if (payload is HostWritePayload.Delete) DirtyOp.DELETE else DirtyOp.WRITE

    /**
     * Task 4.2.3a: factored out of both [flushHostWrite]'s proactive pre-write check and its
     * reactive post-failure re-query (Task 4.4.1a) so the two call sites cannot drift out of sync.
     */
    private fun mapPermissionResultToAccessState(result: String): HostAccessState = when (result) {
        "prompt" -> HostAccessState.PromptNeeded
        else -> HostAccessState.Denied
    }

    /**
     * Task 4.1.1b (Story 4.1.1) / Epic 1.7 (Task 1.7.1b): coalescing write-through scheduler,
     * mirroring [PlatformFileSystem]'s existing `scheduleMarkerWrite` "at most one flush in
     * flight, trailing writes coalesce" idiom, generalized to per-path via [hostWriteInFlight]/
     * [hostWriteDirtyDuringFlush] instead of a single pair of scalars.
     *
     * [path] is the *absolute* OPFS path — the same parameter `writeFile`/`writeFileBytes`/
     * `deleteFile` already receive and the same key convention [CacheAccess.opfsWriteDeferredFor]
     * uses — re-keyed internally to repo-relative for [hostWritePending]/[hostWriteInFlight],
     * matching [runHostReconciliation]'s convention.
     *
     * Not a `suspend fun`: `writeFile`/`writeFileBytes`/`deleteFile` are synchronous
     * `FileSystem`-interface methods (Task 4.3.1a/b/c's "one-line delegation" call sites), so all
     * async work here — the Epic 1.7 await, the permission check, the actual write — runs inside
     * an internally-launched coroutine.
     *
     * **Epic 1.7 scope expansion**: awaits [path]'s in-flight OPFS-persisting write (if any) via
     * [CacheAccess.opfsWriteDeferredFor] *before* this edit is added to [hostWritePending] —
     * closes the crash window where a host push could otherwise race ahead of the edit actually
     * landing in OPFS. [hostWritePending] is deliberately populated only after this await
     * resolves (see `HostDirectorySyncReconciliationTest.kt`'s
     * `scheduleHostWriteThrough_should_NotContainPathUntilOpfsWriteDeferredResolves_...` mechanism
     * regression test).
     *
     * **Coalescing**: [hostWriteLatestPayload] always holds the most recent payload for a path. A
     * call arriving while a flush cycle already owns that path ([hostWriteInFlight]) only updates
     * the payload and marks [hostWriteDirtyDuringFlush] — it never launches a second concurrent
     * flush cycle. [flushHostWrite] itself re-reads the latest payload (and consumes the dirty
     * marker) immediately after its own first suspension point (the proactive permission check),
     * so a coalesced update delivered while that very attempt was suspended there is folded into
     * the *same* write instead of requiring a redundant follow-up one — this is what makes Story
     * 4.1.1's "exactly one write of the latest content" guarantee hold even for a burst that
     * lands before the first flush's actual host write begins.
     *
     * **Epic 7.1 addition**: returns a [Deferred] ([hostWriteCompletion]) that resolves once
     * [path]'s owning flush cycle — including every coalesced follow-up — has fully finished.
     * Existing synchronous call sites (`writeFile`/`writeFileBytes`/`deleteFile`) simply discard
     * it, exactly as they discarded this method's previous `Unit` return; [renameHostFile] is the
     * first caller that actually awaits it.
     */
    fun scheduleHostWriteThrough(path: String, payload: HostWritePayload): Deferred<Unit> {
        val repoRelative = repoRelativePath(path)
        if (repoRelative == null) {
            // Bug fix: hostGraphOpfsPath is unset/mismatched right now — never enqueue under an
            // absolute-path key (see repoRelativePath's doc comment for why that key is fatal).
            // Reconciliation's BrowserOnlyNeedsPush pass picks this path up correctly once
            // hostGraphOpfsPath is valid again, so dropping this attempt here is safe, not silent.
            logger.warn("scheduleHostWriteThrough: no valid host-relative path for '$path' yet, deferring to reconciliation")
            return CompletableDeferred(Unit)
        }
        val opfsWriteDeferred = cacheAccess.opfsWriteDeferredFor(path)
        val completion = hostWriteCompletion.getOrPut(repoRelative) { CompletableDeferred() }
        scope.launch {
            try {
                // Epic 1.7: never let a host push race ahead of the edit actually landing in OPFS.
                opfsWriteDeferred?.await()

                hostWriteLatestPayload[repoRelative] = payload
                hostWritePending[repoRelative] =
                    DirtyEntry(dirtyOpFor(payload), Clock.System.now().toEpochMilliseconds())
                updatePendingCount()

                if (repoRelative in hostWriteInFlight) {
                    hostWriteDirtyDuringFlush += repoRelative
                    return@launch
                }
                claimAndFlushHostWrite(repoRelative)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // Bug fix (code-review repair loop): opfsWriteDeferred?.await() above (or the
                // bookkeeping immediately following it) can throw *before* this call determines
                // whether it owns this path's flush cycle. Previously nothing completed
                // hostWriteCompletion[repoRelative] in that case, so renameHostFile's .await() on
                // this same Deferred would hang forever. Complete it here only if no other
                // still-running owner will complete it later — hostWriteInFlight not containing
                // this path means either nobody has claimed ownership yet, or the owner already
                // finished and cleared it itself; if another call's flush cycle is still actively
                // running (path still present in hostWriteInFlight), leave the Deferred alone so
                // that owner's own finally block is the one that eventually completes it.
                if (repoRelative !in hostWriteInFlight) {
                    hostWriteCompletion.remove(repoRelative)?.complete(Unit)
                }
            }
        }
        return completion
    }

    /**
     * Task 4.2.1a/b/c, 4.2.2a, 4.2.3a, 4.4.1a: performs one host-directory write attempt for
     * [repoRelative] against [hostWriteLatestPayload]'s value, read fresh right after this
     * function's own first suspension point — see [scheduleHostWriteThrough]'s doc comment.
     *
     * Epic 6.1 (Task 6.1.1a): the write critical section — freshness check through the successful
     * dequeue/hash-update — runs inside [WebLock.withLock] keyed by
     * [FolderSyncLockNaming.writeLockNameFor], so two tabs' `flushHostWrite` calls for the same
     * path never interleave their `createWritable()`/`write()`/`close()` sequence
     * (`research/pitfalls.md` §1.5's `'siloed'`-mode last-write-wins race). The proactive
     * permission pre-check (Task 4.2.3a) deliberately stays *outside* the lock — it touches no
     * shared write state, and per `GitWriteLock`'s documented scope discipline
     * (`GitWriteLock.kt:47-55`) a lock should cover only the actual critical section, never be
     * widened to include independent preflight checks. Uses [graphId] (this instance's immutable
     * constructor value), matching every other lock-name derivation in this class.
     *
     * Bug fix (historical — kept correct by Epic 1.1's per-graph-instance migration): [handle] and
     * [opfsPath] are both snapshotted together here, at the very first line, and used consistently
     * for the rest of this call — never re-read from the live [hostDirHandle]/[hostGraphOpfsPath]
     * fields after a suspension point (`opfsWriteDeferred?.await()` in [scheduleHostWriteThrough],
     * the permission-check `await()` below, or any `await()` inside the write itself). This
     * matters even more now that a graph switch discards this whole instance rather than
     * reconnecting it (Epic 1.1, Task 1.1.2c's regression test): an in-flight write dispatched
     * before `close()` must still settle against *this* instance's own [handle]/[opfsPath], never
     * a subsequently-constructed instance's state — which the entry-time snapshot already
     * guarantees, since there is no shared mutable field left for it to reach across instances.
     * Snapshotting both together keeps this call self-consistently scoped to whichever graph this
     * instance was constructed for.
     */
    private suspend fun flushHostWrite(repoRelative: String) {
        val handle = hostDirHandle ?: return
        val opfsPath = hostGraphOpfsPath

        // Task 4.2.3a: proactive permission check — *before* any write attempt is made, not only
        // reactively after one has already failed (research/pitfalls.md §1.1).
        val access = queryHandlePermission(handle)
        if (access != "granted") {
            setHostAccessState(mapPermissionResultToAccessState(access))
            onHostWriteFailed(
                DomainError.FileSystemError.WriteFailed(repoRelative, "Host directory permission is '$access'"),
            )
            return
        }

        WebLock.withLock(FolderSyncLockNaming.writeLockNameFor(graphId, repoRelative)) {
            val payload = hostWriteLatestPayload[repoRelative] ?: return@withLock
            hostWriteDirtyDuringFlush -= repoRelative

            val fullPath = if (opfsPath != null) "$opfsPath/$repoRelative" else repoRelative

            try {
                when (payload) {
                    is HostWritePayload.Text -> {
                        val (dir, fileName) = resolveHostEntry(handle, repoRelative, create = true)
                        val fileHandle = getFileHandle(dir, fileName, true)
                        // Task 4.2.1a: pre-write freshness check — text payloads only. Re-checked
                        // fresh under the lock, so a tab that just lost the race for this path
                        // sees the winner's just-written content here, not a stale pre-lock read.
                        val currentHostContent = readOpfsFile(fileHandle)
                        val knownHash = hostContentHashes[fullPath]
                        if (currentHostContent != null && knownHash != null && currentHostContent.hashCode() != knownHash) {
                            // Full path, not repoRelative — GraphLoader's journal detection matches
                            // on "/journals/", which a graph-root-relative path lacks.
                            onHostConflict(GraphRootedPath.of(fullPath, opfsPath), currentHostContent)
                            return@withLock
                        }
                        val writable: JsAny = fileHandleCreateWritable(fileHandle).await()
                        writableWrite(writable, payload.content).await<JsAny>()
                        writableClose(writable).await<JsAny>()
                        hostContentHashes[fullPath] = payload.content.hashCode()
                    }
                    is HostWritePayload.Bytes -> {
                        // Task 4.2.2a: paranoid-mode — no hash guard. Bytes never round-trip through
                        // the String-typed onHostConflict (adversarial-review.md Blocker 4's rationale
                        // — see runHostReconciliation's `.md.stek` branch), and FileRegistry.kt's
                        // documented "modtime change alone is sufficient signal" rule for encrypted
                        // files means no live bytes-aware conflict signal exists yet either — this
                        // branch deliberately skips a freshness check entirely rather than perform a
                        // read whose mismatch has nowhere safe to be routed.
                        val (dir, fileName) = resolveHostEntry(handle, repoRelative, create = true)
                        val fileHandle = getFileHandle(dir, fileName, true)
                        val writable: JsAny = fileHandleCreateWritable(fileHandle).await()
                        writableWriteBuffer(writable, payload.data.toJsArrayBuffer()).await<JsAny>()
                        writableClose(writable).await<JsAny>()
                    }
                    is HostWritePayload.Delete -> {
                        val (dir, fileName) = resolveHostEntry(handle, repoRelative, create = false)
                        dirRemoveEntry(dir, fileName).await<JsAny>()
                        hostContentHashes.remove(fullPath)
                    }
                }

                // Task 4.2.1c: dequeue + bookkeeping on success.
                hostWritePending.remove(repoRelative)
                updatePendingCount()
                hostModTimes[fullPath] = Clock.System.now().toEpochMilliseconds()
                _hostWriteStuckFlow.value = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                handleFlushFailure(repoRelative, handle, e)
            }
        }
    }

    /**
     * BUG fix (stuck folder-write recovery): re-attempts [flushHostWrite] for every
     * [hostWritePending] entry not already owned by an in-flight [scheduleHostWriteThrough] flush
     * cycle. Called once per [startHostDirectoryPolling] tick, so [effectivePollIntervalMs] is
     * this retry's implicit backoff — no separate timer/backoff state needed.
     *
     * Mirrors [scheduleHostWriteThrough]'s own "claim ownership via [hostWriteInFlight], loop
     * while [hostWriteDirtyDuringFlush], release in `finally`" shape so a write that arrives via
     * [scheduleHostWriteThrough] *while* this retry owns the path coalesces into this attempt
     * instead of racing a second concurrent flush for the same path. Safe to call when
     * [hostWritePending] is empty (no-op) or when every entry is already in-flight (also a no-op)
     * — this runs unconditionally every tick rather than gating on [hostWriteStuckFlow], since that
     * flag reflects only the *most recently attempted* path, not every stuck path.
     *
     * Snapshots [hostWritePending]'s keys before iterating: [flushHostWrite] mutates
     * [hostWritePending] (removing an entry on success), which would otherwise throw a
     * `ConcurrentModificationException` mid-iteration.
     */
    internal suspend fun retryStuckHostWrites() {
        if (hostDirHandle == null) return
        val candidates = hostWritePending.keys.toList().filter { it !in hostWriteInFlight }
        for (repoRelative in candidates) {
            claimAndFlushHostWrite(repoRelative)
        }
    }

    /**
     * Shared claim/flush/release logic for [scheduleHostWriteThrough] and [retryStuckHostWrites].
     * [NonCancellable]: a dispatched browser write continues regardless of [close] cancelling
     * this scope, so cancelling here would desync [hostContentHashes] from disk.
     * [HOST_WRITE_FLUSH_TIMEOUT_MS]: bounds that immunity so a genuinely stuck browser call
     * can't leak this instance forever — [retryStuckHostWrites] retries after a timeout.
     */
    private suspend fun claimAndFlushHostWrite(repoRelative: String) {
        hostWriteInFlight += repoRelative
        try {
            withContext(NonCancellable) {
                try {
                    // Dispatchers.Default explicitly (not just inherited) so the timeout is
                    // always measured against a real clock — retryStuckHostWrites is called
                    // directly (not via scope.launch) from some tests running on runTest's
                    // virtual-time dispatcher, which auto-advances straight past a withTimeout
                    // that inherits it, firing the timeout the moment this suspends at all.
                    withContext(Dispatchers.Default) {
                        withTimeout(HOST_WRITE_FLUSH_TIMEOUT_MS) {
                            do {
                                flushHostWrite(repoRelative)
                            } while (repoRelative in hostWriteDirtyDuringFlush)
                        }
                    }
                } catch (e: TimeoutCancellationException) {
                    logger.warn(
                        "claimAndFlushHostWrite: '$repoRelative' exceeded ${HOST_WRITE_FLUSH_TIMEOUT_MS}ms, " +
                            "abandoning this attempt — retryStuckHostWrites will retry it",
                        e,
                    )
                }
            }
        } finally {
            hostWriteInFlight -= repoRelative
            hostWriteCompletion.remove(repoRelative)?.complete(Unit)
            repollIfSuppressedDuringFlush(repoRelative)
        }
    }

    /**
     * Shared by [scheduleHostWriteThrough] and [retryStuckHostWrites]'s `finally` blocks — both
     * clear [hostWriteInFlight] for a path independently, so both must also check
     * [hostWriteSuppressedDuringFlush] or a path whose in-flight ownership passes through
     * [retryStuckHostWrites] (a "stuck" write under repeated retry) reopens the exact silent-loss
     * window this mechanism exists to close.
     */
    private suspend fun repollIfSuppressedDuringFlush(repoRelative: String) {
        if (!hostWriteSuppressedDuringFlush.remove(repoRelative)) return
        val handle = hostDirHandle
        val rootOpfsPath = hostGraphOpfsPath
        if (handle != null && rootOpfsPath != null) {
            pollHostDirectoryOnce(handle, rootOpfsPath)
        }
    }

    /**
     * Task 3.2.1a's traversal shape, rooted at [rootHandle] (the host directory handle) rather
     * than `getOpfsRoot()` — resolves [repoRelative]'s parent directory (creating intermediate
     * directories when [create] is true, mirroring [opfsWriteFile]'s own segment walk) and returns
     * it alongside the final path segment (the file/entry name).
     */
    private suspend fun resolveHostEntry(rootHandle: JsAny, repoRelative: String, create: Boolean): Pair<JsAny, String> {
        val parts = repoRelative.split("/")
        var dir: JsAny = rootHandle
        for (part in parts.dropLast(1)) {
            dir = getDirectoryHandle(dir, part, create)
        }
        return dir to parts.last()
    }

    /**
     * Task 4.4.1a: classifies a thrown [flushHostWrite] failure. `NotFoundError`-shaped messages
     * (the stored handle no longer resolves — directory moved/deleted outside the browser)
     * transition to [HostAccessState.Disconnected]. Every other failure (`NotAllowedError`-shaped,
     * or defensively any other error — permission revocation is not guaranteed to surface a
     * distinctly-named error per research/pitfalls.md §1.1) re-queries [queryHandlePermission]: a
     * `"prompt"`/`"denied"` result means the grant really is gone, mapped via
     * [mapPermissionResultToAccessState]; a re-query that still returns `"granted"` means this was
     * a genuinely transient failure (quota, brief I/O blip) — [hostAccessStateFlow] is left
     * untouched and [_hostWriteStuckFlow] is set instead (Task 4.4.1c's `SyncDegraded` signal). In
     * every branch, [repoRelative] stays queued in [hostWritePending] (never dequeued here) and
     * [onHostWriteFailed] fires exactly once. Never lets the exception escape uncaught.
     */
    private suspend fun handleFlushFailure(repoRelative: String, handle: JsAny, e: Throwable) {
        val message = e.message ?: "unknown"
        // Bug fix: this was the only path a stuck write ever took, and it never logged the actual
        // exception — the console showed a healthy "Granted" state while writes failed silently.
        logger.warn("flushHostWrite failed for '$repoRelative': $message", e)
        if (message.contains("NotFoundError", ignoreCase = true)) {
            setHostAccessState(HostAccessState.Disconnected(message))
            // Epic 5.1/5.2: the stored handle no longer resolves — stop polling/treating the
            // observer as active for it. hostDirHandle itself is deliberately left set (matches
            // this method's existing doc comment: no field-clearing "disconnect" flow exists yet),
            // but effectivePollIntervalMs()/pollHostDirectoryOnce should not keep firing against a
            // handle that's known to no longer resolve.
            stopHostDirectoryPolling()
            observerConfirmedActive = false
        } else {
            val requery = queryHandlePermission(handle)
            if (requery == "granted") {
                _hostWriteStuckFlow.value = true
            } else {
                setHostAccessState(mapPermissionResultToAccessState(requery))
            }
        }
        onHostWriteFailed(DomainError.FileSystemError.WriteFailed(repoRelative, message))
    }

    // ── Epic 7.1 (Story 7.1.1): HostRenameOp — write-new, verify, delete-old ──────────────────
    /**
     * Task 7.1.1a/7.1.1b: the two-phase [HostRenameOp] protocol that propagates an in-app page
     * rename to the host directory. Writes [to]'s content through the existing
     * [scheduleHostWriteThrough]/[flushHostWrite] machinery (Epic 4.1/4.2 — `WebLock`-guarded per
     * Epic 6.1's [FolderSyncLockNaming.writeLockNameFor] lock), **awaits that specific flush's
     * completion** via the returned [Deferred] (not merely its enqueue — see
     * [scheduleHostWriteThrough]'s Epic 7.1 doc note), then reads the new host file back and
     * compares its hash against [content] before deleting [from]. Deliberately never relies on
     * `FileSystemHandle.move()` (inconsistent browser support — `research/architecture.md`'s
     * documented rationale) and deliberately never opens a second, unlocked write path — the
     * delete goes through the identical [HostWritePayload.Delete] dispatch (Task 4.3.1c) every
     * other host delete uses — its completion is awaited too, so this function does not return
     * until the entire two-phase protocol (write, verify, delete-or-leave-in-place) has settled.
     *
     * **Fail-safe, not fail-destructive** (Task 7.1.1b): a mismatched hash, a missing new file, or
     * a thrown read error are all treated identically — [from] is left in place and only a
     * diagnostic line is logged. [from] is deleted only on a confirmed-matching verification. This
     * closes the "crash between write-new and delete-old" window from `research/pitfalls.md` §2
     * item 3 as tightly as a browser sandbox allows — not atomic, but the old file is never removed
     * until the new one is confirmed present with matching content.
     *
     * A `null` [hostDirHandle] (no host directory connected) is a no-op — mirrors every other
     * `HostDirectorySync` entry point's "nothing to sync" contract.
     */
    suspend fun renameHostFile(from: String, to: String, content: String) {
        val handle = hostDirHandle ?: return

        scheduleHostWriteThrough(to, HostWritePayload.Text(content)).await()

        val repoRelativeTo = repoRelativePath(to)
        val verified = if (repoRelativeTo == null) {
            logger.warn("renameHostFile: no valid host-relative path for '$to', skipping verification")
            false
        } else {
            try {
                val (dir, fileName) = resolveHostEntry(handle, repoRelativeTo, create = false)
                val fileHandle = getFileHandle(dir, fileName, false)
                val readBack = readOpfsFile(fileHandle)
                readBack != null && readBack.hashCode() == content.hashCode() && readBack == content
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                logger.warn("renameHostFile: failed to verify '$to' after write: ${e.message}", e)
                false
            }
        }

        if (verified) {
            scheduleHostWriteThrough(from, HostWritePayload.Delete).await()
        } else {
            logger.warn(
                "renameHostFile: verification failed for '$to', leaving '$from' in place " +
                    "(fail-safe, not fail-destructive)",
            )
        }
    }

    /**
     * Task 7.1.2a (Story 7.1.2, adversarial-review.md Blocker 5): purely observability — logs when
     * a newly-imported [ReconciliationOutcome.HostOnlyNew] path's content coincidentally matches
     * ([matches]) another path already present in [cacheAccess] under [opfsPath], **and does
     * nothing else**: no deletion, no host mutation, no [hostWritePending] entry. A coincidental
     * content match between two genuinely-unrelated pages is common enough in this domain (empty
     * journal pages, template stubs, boilerplate — Logseq-style outliners routinely produce many
     * byte-identical pages) that auto-deleting on this signal alone was assessed as a net-negative
     * trade during planning — worse than the interrupted-rename duplication it would "fix," since
     * it risks destroying a legitimate, unrelated page on a false positive. This project
     * deliberately accepts a visible, recoverable duplicate over that risk (`research/pitfalls.md`
     * §2 item 3; see the Domain Glossary's `HostRenameOp` entry and Story 7.1.2's design note).
     * Logs (and returns after) only the first match found — additional coincidental matches would
     * only ever produce redundant log lines for the same non-action.
     */
    private fun logPossibleStaleRenameDuplicate(path: String, opfsPath: String, matches: (otherPath: String) -> Boolean) {
        for (otherPath in cacheAccess.keysUnder(opfsPath)) {
            if (otherPath == path) continue
            if (matches(otherPath)) {
                logger.info(
                    "reconciliation: possible stale-rename duplicate: " +
                        "${path.removePrefix("$opfsPath/")} matches content of ${otherPath.removePrefix("$opfsPath/")}",
                )
                return
            }
        }
    }

    companion object {
        /**
         * Upper bound on one [claimAndFlushHostWrite] attempt — conservative and not measured
         * against real-world stalls; tune down if this ever proves too patient, or up if a slow
         * real device/large file legitimately needs longer than this before
         * [retryStuckHostWrites] gets a chance to retry.
         */
        private const val HOST_WRITE_FLUSH_TIMEOUT_MS = 30_000L

        /**
         * Epic 1.2 (Story 1.2.1, Task 1.2.1a): test-only construction path replacing the retired
         * `graphIdProvider`-closure shape's direct-field-poke pattern (`sync.hostDirHandle =`/
         * `sync.hostGraphOpfsPath =` after construction). [connectedHandle]/[opfsPath] are set
         * together as one atomic step — never one without the other — matching the PR #293 fix's
         * core invariant that these two fields are always consistent with each other.
         *
         * `onHostConflict`/`onHostBytesConflict`/`onHostWriteFailed` are **not** parameters here —
         * a caller that needs to observe them still assigns the returned instance's `internal var`
         * directly. When left unset, they default to exactly what the production constructor
         * defaults to: `onHostConflict`/`onHostBytesConflict` buffer into their pending lists
         * (never silently discarding), and `onHostWriteFailed` is a no-op. A test relying on
         * `forTest(...)` without explicitly wiring one of these three should not assume it fires.
         */
        fun forTest(
            graphId: OpfsGraphSlug,
            cacheAccess: CacheAccess,
            scope: CoroutineScope,
            connectedHandle: JsAny? = null,
            opfsPath: String? = null,
        ): HostDirectorySync {
            val sync = HostDirectorySync(graphId = graphId, cacheAccess = cacheAccess, scopeOverride = scope)
            if (connectedHandle != null && opfsPath != null) {
                sync.hostDirHandle = connectedHandle
                sync.hostGraphOpfsPath = opfsPath
            }
            return sync
        }
    }
}

/**
 * Task 3.1.2b: per-category tally of [ReconciliationOutcome]s produced by one
 * [HostDirectorySync.runHostReconciliation] pass — the return value that exposes classification
 * counts to UI wiring (`FolderSyncReconciliationProgress`'s summary state) rather than only the
 * `println` observability line.
 */
data class ReconciliationSummary(
    val identical: Int,
    val hostChangedConflict: Int,
    val hostOnlyNew: Int,
    val browserOnlyNeedsPush: Int,
)

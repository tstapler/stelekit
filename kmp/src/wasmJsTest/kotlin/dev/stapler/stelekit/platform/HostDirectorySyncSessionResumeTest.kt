// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.platform

import dev.stapler.stelekit.browser.reconnectLinkedFolderAtBoot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

// js() calls must be top-level functions in Kotlin/Wasm — not inside a class or companion object,
// and (unlike Kotlin/JS) cannot close over a surrounding function's local variables — only their
// own parameters. Call-count assertions therefore route through a JS global, mirroring
// `Main.kt`'s `setShouldWarnMirror`/`window.__stelekit_should_warn` idiom, reset before each use.

/** Mirrors [HostDirectoryInteropTest.kt]'s private `fakeHandleWithPermissionResult` — a fake handle
 * whose `queryPermission`/`requestPermission` both resolve to [result]. */
private fun fakeHandleWithPermissionResult(result: String): JsAny = js(
    """
    ({
        queryPermission: function(opts) { return Promise.resolve(result); },
        requestPermission: function(opts) { return Promise.resolve(result); }
    })
    """,
)

private fun resetRequestPermissionCallCount(): Unit = js("window.__stelekit_test_request_permission_calls = 0")
private fun requestPermissionCallCount(): Int = js("(window.__stelekit_test_request_permission_calls | 0)")

/** `queryPermission` always resolves `"granted"`; `requestPermission` also resolves `"granted"` but
 * increments the shared JS-global call counter — used to prove silent resume never calls it. */
private fun fakeHandleGrantedCountingRequestPermission(): JsAny = js(
    """
    ({
        queryPermission: function(opts) { return Promise.resolve('granted'); },
        requestPermission: function(opts) {
            window.__stelekit_test_request_permission_calls = (window.__stelekit_test_request_permission_calls | 0) + 1;
            return Promise.resolve('granted');
        }
    })
    """,
)

/** `queryPermission` resolves `"prompt"`; `requestPermission` resolves `"denied"` and increments
 * the shared JS-global call counter — used to prove exactly one prompt is shown, no retry loop. */
private fun fakeHandlePromptThenCountingDeniedRequestPermission(): JsAny = js(
    """
    ({
        queryPermission: function(opts) { return Promise.resolve('prompt'); },
        requestPermission: function(opts) {
            window.__stelekit_test_request_permission_calls = (window.__stelekit_test_request_permission_calls | 0) + 1;
            return Promise.resolve('denied');
        }
    })
    """,
)

/** Temporarily replaces `navigator.storage.persist` with a counting stub; returns whatever was
 * there so it can be restored. Call count is read via [storagePersistCallCount]. */
private fun stubStoragePersistCounting(): JsAny? = js(
    """
    (function() {
        var original = navigator.storage.persist;
        window.__stelekit_test_persist_calls = 0;
        navigator.storage.persist = function() {
            window.__stelekit_test_persist_calls = (window.__stelekit_test_persist_calls | 0) + 1;
            return Promise.resolve(true);
        };
        return original || null;
    })()
    """,
)

private fun storagePersistCallCount(): Int = js("(window.__stelekit_test_persist_calls | 0)")

/** Stubs `navigator.storage.persist` to return a Promise that never resolves — proves a caller
 * that doesn't await it (fire-and-forget) is never blocked by it. */
private fun stubStoragePersistToHangForever(): JsAny? = js(
    """
    (function() {
        var original = navigator.storage.persist;
        navigator.storage.persist = function() { return new Promise(function() {}); };
        return original || null;
    })()
    """,
)

private fun restoreStoragePersist(original: JsAny?): Unit = js("navigator.storage.persist = original")

// ── Local showDirectoryPicker stubbing for connectHostDirectory (mirrors
// HostDirectorySyncReconciliationTest.kt's idiom, duplicated per-file per this suite's convention) ─

private fun stubShowDirectoryPickerToResolveForSessionResumeTest(handle: JsAny): JsAny? = js(
    """
    (function() {
        var original = window.showDirectoryPicker;
        window.showDirectoryPicker = function() { return Promise.resolve(handle); };
        return original || null;
    })()
    """,
)

private fun restoreShowDirectoryPickerForSessionResumeTest(original: JsAny?): Unit = js(
    """
    (function() { window.showDirectoryPicker = original; })()
    """,
)

// emptyRootDir() (an empty fake FileSystemDirectoryHandle) is shared from HostDirectoryTestFixtures.kt.

/** Mirrors [HostDirectorySyncReconciliationTest.kt]'s private `withGrantedPermission` — stamps
 * `queryPermission`/`requestPermission` (both resolving `"granted"`) onto a walkable
 * `rootDir(...)`-built fixture, so a single fake satisfies both `requestHostDirectoryAccess`'s
 * permission check and the `runHostReconciliation` walk it launches on the granted branch. */
private fun withGrantedPermissionForSessionResumeTest(dirHandle: JsAny): JsAny = js(
    """
    (function() {
        dirHandle.queryPermission = function(opts) { return Promise.resolve('granted'); };
        dirHandle.requestPermission = function(opts) { return Promise.resolve('granted'); };
        return dirHandle;
    })()
    """,
)

private fun pendingPermissionHandle(): JsAny = js(
    """
    ({ queryPermission: function() {
        return new Promise(function(resolve) { window.__stelekit_test_resolve_permission = resolve; });
    } })
    """,
)

private fun resolveLatePermission(): Unit = js("window.__stelekit_test_resolve_permission('granted')")
private fun flushPromiseJobs(): kotlin.js.Promise<JsAny?> = js("Promise.resolve(null)")

/**
 * Epic 2.5 (Story 2.5.2): coverage for `HostDirectorySync.reconnectHostDirectory`'s dispatch
 * branches (Story 2.2.1's non-reconciliation-focused half — the reconciliation-parity and
 * non-blocking-launch assertions live in `HostDirectorySyncReconciliationTest.kt`, per that file's
 * "Deferred tests" doc comment, which this dispatch also fills in), `requestHostDirectoryAccess`'s
 * one-click resume (Story 2.2.2), and `storage.persist()`'s fire-and-forget wiring (Story 2.4.1).
 *
 * Every test overrides [HostDirectorySync.lookupPersistedHandle] directly instead of routing a
 * fake handle through a real IndexedDB round trip — see that field's doc comment for why (fake
 * handle objects here carry function-valued `queryPermission`/`requestPermission` own properties,
 * which fail IndexedDB's structured clone algorithm; real `FileSystemDirectoryHandle` instances do
 * not have this problem, so this is purely a test-double limitation, not a production concern).
 * `idbGetHandle`/`idbPutHandle`/`persistHostHandle` round-trip coverage itself lives in
 * `HostDirectorySyncHandleRetentionTest.kt`/`HostDirectoryInteropTest.kt`.
 */
private fun stubSessionResumePicker(handle: JsAny): JsAny? = js("""(() => {
    const previous = window.showDirectoryPicker;
    window.showDirectoryPicker = () => Promise.resolve(handle);
    return previous || null;
})()""")
private fun restoreSessionResumePicker(previous: JsAny?): Unit = js("window.showDirectoryPicker = previous")

private fun pendingRecoveryHandle(): JsAny = js("""(() => {
    globalThis.__stelekitRecoveryResolve = null;
    return {queryPermission: () => Promise.resolve('prompt'),
        requestPermission: () => new Promise(resolve => { globalThis.__stelekitRecoveryResolve = resolve; }),
        values: async function*(){}, entries: async function*(){}};
})()""")
private fun deniedRecoveryHandle(): JsAny = js("""(() => {
    globalThis.__stelekitRecoveryRequested = false;
    return {queryPermission: () => Promise.resolve('prompt'), requestPermission: () => {
        globalThis.__stelekitRecoveryRequested = true; return Promise.resolve('denied');
    }};
})()""")
private fun recoveryRequestInvoked(): Boolean = js("globalThis.__stelekitRecoveryRequested === true")
private fun resolveRecoveryDenied(): Unit = js("globalThis.__stelekitRecoveryResolve('denied')")
private fun resolveRecoveryGranted(): Unit = js("globalThis.__stelekitRecoveryResolve('granted')")

class HostDirectorySyncSessionResumeTest {

    @Test
    fun bootReconnect_timesOutPendingLookup_withoutAttachingLateHandle() = runTest {
        val sync = newSync("g", FakeCacheAccess(), backgroundScope)
        val pending = CompletableDeferred<Pair<JsAny, String>?>()
        sync.lookupPersistedHandle = { pending.await() }
        var result: HostAccessState? = null
        val boot = launch { result = reconnectLinkedFolderAtBoot(sync, "g", timeoutMs = 100) }
        advanceUntilIdle()
        assertEquals(HostAccessState.PromptNeeded, result)
        pending.complete(fakeHandleWithPermissionResult("granted") to "/stelekit/g")
        runCurrent()
        boot.join()
        assertNull(sync.hostDirHandle)
        assertNull(sync.hostGraphOpfsPath)
        assertEquals(HostAccessState.PromptNeeded, sync.hostAccessStateFlow.value)
    }

    private fun useVirtualPermissionTimeouts(sync: HostDirectorySync) {
        sync.permissionProbe = { handle, timeoutMs ->
            kotlinx.coroutines.withTimeoutOrNull(timeoutMs) { queryHandlePermission(handle) } ?: "prompt"
        }
        sync.recoveryPermissionAwait = { permission, timeoutMs ->
            kotlinx.coroutines.withTimeoutOrNull(timeoutMs) { jsAnyToUtf8String(permission.await<kotlin.js.JsString>()) } ?: "prompt"
        }
    }

    @Test
    fun bootReconnect_timesOutPermissionPromise_andIgnoresLateGrant() = runTest {
        val sync = newSync("g", FakeCacheAccess(), backgroundScope)
        useVirtualPermissionTimeouts(sync)
        val handle = pendingPermissionHandle()
        sync.lookupPersistedHandle = { handle to "/stelekit/g" }
        val stages = mutableListOf<HostReconnectStage>()
        var state: HostAccessState? = null
        val boot = launch {
            state = reconnectLinkedFolderAtBoot(sync, "g", timeoutMs = 5_000, reportStage = { stages.add(it) })
        }
        advanceUntilIdle()
        assertEquals(HostAccessState.PromptNeeded, state)
        assertEquals(HostAccessState.PromptNeeded, sync.hostAccessStateFlow.value)
        assertEquals(listOf(HostReconnectStage.SavedHandleLookup, HostReconnectStage.FolderPermissionCheck), stages)
        resolveLatePermission()
        flushPromiseJobs().await<JsAny?>()
        runCurrent()
        boot.join()
        assertNull(sync.hostDirHandle)
        assertNull(sync.hostGraphOpfsPath)
        assertEquals(HostAccessState.PromptNeeded, sync.hostAccessStateFlow.value)
    }

    @Test
    fun pendingLookup_cannotResurrectState_afterUnlinkOrClose() = runTest {
        for (close in listOf(false, true)) for (missing in listOf(false, true)) {
            val sync = newSync("g", FakeCacheAccess(), backgroundScope)
            val lookup = CompletableDeferred<Pair<JsAny, String>?>()
            sync.lookupPersistedHandle = { lookup.await() }
            val reconnect = launch { sync.reconnectHostDirectory("g") }
            runCurrent()
            if (close) sync.close() else withContext(Dispatchers.Default) { sync.unlinkHostDirectory() }
            val expected = sync.hostAccessStateFlow.value
            lookup.complete(if (missing) null else fakeHandleWithPermissionResult("prompt") to "/old")
            reconnect.join()
            assertEquals(expected, sync.hostAccessStateFlow.value)
            assertNull(sync.beginHostDirectoryAccessRequest())
            assertNull(sync.hostDirHandle)
            sync.close()
        }
    }

    @Test
    fun pendingLookup_cannotReplaceNewerReconnect_forMissingOrPresentResult() = runTest {
        for (missing in listOf(false, true)) {
            val sync = newSync("g", FakeCacheAccess(), backgroundScope)
            val oldLookup = CompletableDeferred<Pair<JsAny, String>?>()
            sync.lookupPersistedHandle = { oldLookup.await() }
            val old = launch { sync.reconnectHostDirectory("g") }
            runCurrent()
            val current = fakeHandleWithPermissionResult("prompt")
            sync.lookupPersistedHandle = { current to "/current" }
            withContext(Dispatchers.Default) { sync.reconnectHostDirectory("g") }
            oldLookup.complete(if (missing) null else fakeHandleWithPermissionResult("prompt") to "/old")
            old.join()
            assertEquals(HostAccessState.PromptNeeded, sync.hostAccessStateFlow.value)
            assertEquals("/current", assertNotNull(sync.beginHostDirectoryAccessRequest()).path)
            sync.close()
        }
    }

    @Test
    fun recoveryToken_cannotAuthorizeDifferentCachedFolder() = runTest {
        withContext(Dispatchers.Default) {
            val sync = newSync("g", FakeCacheAccess(), backgroundScope)
            val a = pendingRecoveryHandle()
            sync.lookupPersistedHandle = { a to "/a" }
            sync.reconnectHostDirectory("g")
            val requestA = assertNotNull(sync.beginHostDirectoryAccessRequest())
            val b = fakeHandleWithPermissionResult("prompt")
            sync.lookupPersistedHandle = { b to "/b" }
            sync.reconnectHostDirectory("g")
            resolveRecoveryGranted()
            assertEquals(HostAccessState.PromptNeeded, sync.completeHostDirectoryAccessRequest(requestA))
            assertNull(sync.hostDirHandle)
            assertEquals("/b", assertNotNull(sync.beginHostDirectoryAccessRequest()).path)
            sync.close()
        }
    }

    @Test
    fun pendingRecovery_cannotAttachAfterUnlinkOrClose() = runTest {
        for (close in listOf(false, true)) {
            val sync = newSync("g", FakeCacheAccess(), backgroundScope)
            val handle = pendingRecoveryHandle()
            sync.lookupPersistedHandle = { handle to "/g" }
            withContext(Dispatchers.Default) { sync.reconnectHostDirectory("g") }
            val request = assertNotNull(sync.beginHostDirectoryAccessRequest())
            val completion = launch { sync.completeHostDirectoryAccessRequest(request) }
            runCurrent()
            if (close) sync.close() else withContext(Dispatchers.Default) { sync.unlinkHostDirectory() }
            val expected = sync.hostAccessStateFlow.value
            resolveRecoveryGranted()
            flushPromiseJobs().await<JsAny?>()
            runCurrent()
            completion.join()
            assertEquals(expected, sync.hostAccessStateFlow.value)
            assertNull(sync.hostDirHandle)
            sync.close()
        }
    }

    @Test
    fun recoveryGate_denialKeepsBootClosed_andGrantResumes() = runTest {
        withContext(Dispatchers.Default) {
            val sync = newSync("g", FakeCacheAccess(), backgroundScope)
            val handle = pendingRecoveryHandle()
            sync.lookupPersistedHandle = { handle to "/stelekit/g" }
            sync.reconnectHostDirectory("g")
            var opened = false
            val boot = launch {
                dev.stapler.stelekit.browser.awaitLinkedFolderRecovery(sync)
                opened = true
            }
            kotlinx.coroutines.yield()
            val button = kotlinx.browser.document.getElementById("linked-folder-reconnect") as org.w3c.dom.HTMLButtonElement
            button.click()
            assertTrue(button.disabled)
            resolveRecoveryDenied()
            flushPromiseJobs().await<JsAny?>()
            kotlinx.coroutines.yield()
            assertFalse(opened)
            assertNull(sync.hostDirHandle)
            button.click()
            resolveRecoveryGranted()
            boot.join()
            assertTrue(opened)
            assertEquals(HostAccessState.Granted, sync.hostAccessStateFlow.value)
            assertNull(kotlinx.browser.document.getElementById("linked-folder-recovery"))
            sync.close()
        }
    }

    @Test
    fun connectHostDirectory_seedsCurrentGraphRecoveryRequest() = runTest {
        withContext(Dispatchers.Default) {
            val sync = newSync("connected", FakeCacheAccess(), backgroundScope)
            val handle = withGrantedPermissionForSessionResumeTest(emptyRootDir())
            val previous = stubSessionResumePicker(handle)
            try {
                assertEquals(HostAccessState.Granted, sync.connectHostDirectory("/stelekit/connected"))
                assertNull(sync.beginHostDirectoryAccessRequest("other"))
                val request = assertNotNull(sync.beginHostDirectoryAccessRequest("connected"))
                assertTrue(request.handle === handle)
                assertEquals("/stelekit/connected", request.path)
                assertEquals(HostAccessState.Granted, sync.completeHostDirectoryAccessRequest(request))
            } finally {
                restoreSessionResumePicker(previous)
                sync.close()
            }
        }
    }

    @Test
    fun mountedReconnect_rejectsWrongGraphBeforeBrowserRequest() = runTest {
        withContext(Dispatchers.Default) {
            val sync = newSync("current", FakeCacheAccess(), backgroundScope)
            val handle = deniedRecoveryHandle()
            sync.lookupPersistedHandle = { handle to "/current" }
            sync.reconnectHostDirectory("current")
            assertNull(sync.beginHostDirectoryAccessRequest("previous"))
            assertFalse(recoveryRequestInvoked())
            val request = assertNotNull(sync.beginHostDirectoryAccessRequest("current"))
            assertTrue(recoveryRequestInvoked())
            assertEquals(HostAccessState.Denied, sync.completeHostDirectoryAccessRequest(request))
            assertNull(sync.hostDirHandle)
            sync.close()
        }
    }

    @Test
    fun recoveryRequest_callsBrowserSynchronously_andRequiresConfirmedGrant() = runTest {
        val sync = newSync("g", FakeCacheAccess(), backgroundScope)
        val handle = deniedRecoveryHandle()
        sync.lookupPersistedHandle = { handle to "/stelekit/g" }
        assertEquals(HostAccessState.PromptNeeded, withContext(Dispatchers.Default) { sync.reconnectHostDirectory("g") })
        val request = assertNotNull(sync.beginHostDirectoryAccessRequest())
        assertTrue(recoveryRequestInvoked())
        assertEquals(HostAccessState.Denied, withContext(Dispatchers.Default) { sync.completeHostDirectoryAccessRequest(request) })
        assertNull(sync.hostDirHandle)
        sync.close()
    }

    @Test
    fun recoveryRequest_timeoutIgnoresLateGrant() = runTest {
        val sync = newSync("g", FakeCacheAccess(), backgroundScope)
        val handle = pendingRecoveryHandle()
        sync.lookupPersistedHandle = { handle to "/stelekit/g" }
        assertEquals(HostAccessState.PromptNeeded, withContext(Dispatchers.Default) { sync.reconnectHostDirectory("g") })
        useVirtualPermissionTimeouts(sync)
        val request = assertNotNull(sync.beginHostDirectoryAccessRequest())
        var state: HostAccessState? = null
        launch { state = sync.completeHostDirectoryAccessRequest(request) }
        advanceUntilIdle()
        assertEquals(HostAccessState.PromptNeeded, state)
        resolveRecoveryGranted()
        flushPromiseJobs().await<JsAny?>()
        runCurrent()
        assertNull(sync.hostDirHandle)
        assertEquals(HostAccessState.PromptNeeded, sync.hostAccessStateFlow.value)
        sync.close()
    }

    @Test
    fun bootReconnect_preservesNoLinkAndPromptSemantics() = runTest {
        val sync = newSync("g", FakeCacheAccess(), backgroundScope)
        sync.lookupPersistedHandle = { null }
        val stages = mutableListOf<HostReconnectStage>()
        assertEquals(HostAccessState.NotApplicable, reconnectLinkedFolderAtBoot(sync, "g", reportStage = { stages.add(it) }))
        assertEquals(listOf(HostReconnectStage.SavedHandleLookup), stages)
        sync.lookupPersistedHandle = { fakeHandleWithPermissionResult("prompt") to "/stelekit/g" }
        val state = withContext(Dispatchers.Default) { reconnectLinkedFolderAtBoot(sync, "g") }
        assertEquals(HostAccessState.PromptNeeded, state)
        assertNull(sync.hostDirHandle)
    }

    @Test
    fun bootReconnect_attachesGrantedHandle() = runTest {
        val sync = newSync("g", FakeCacheAccess(), backgroundScope)
        val handle = withGrantedPermissionForSessionResumeTest(emptyRootDir())
        sync.lookupPersistedHandle = { handle to "/stelekit/g" }
        val state = withContext(Dispatchers.Default) { reconnectLinkedFolderAtBoot(sync, "g") }
        assertEquals(HostAccessState.Granted, state)
        assertEquals(handle, sync.hostDirHandle)
        assertEquals("/stelekit/g", sync.hostGraphOpfsPath)
        sync.close()
    }

    @Test
    fun bootReconnect_promptsInsteadOfFailing_whenSavedLinkUnreadable() = runTest {
        val sync = newSync("g", FakeCacheAccess(), backgroundScope)
        sync.lookupPersistedHandle = { error("Saved link unreadable") }
        assertEquals(HostAccessState.PromptNeeded, reconnectLinkedFolderAtBoot(sync, "g"))
        assertEquals(HostAccessState.PromptNeeded, sync.hostAccessStateFlow.value)
        assertNull(sync.hostDirHandle)
    }

    // Goes through switchActiveGraph and a really unreadable IndexedDB entry. Dispatchers.Default
    // keeps the reconnect timeout on the real clock, or virtual time would fire it instead.
    @Test
    fun switchActiveGraph_replacesGrantedWithPrompt_whenNextLinkIsUnreadable() = runTest {
        val graphA = "switch-granted-${Random.nextInt(0, Int.MAX_VALUE)}"
        val graphB = "switch-unreadable-${Random.nextInt(0, Int.MAX_VALUE)}"
        withContext(Dispatchers.Default) {
            val fs = PlatformFileSystem()
            fs.preload("/stelekit/$graphA")
            val handle = withGrantedPermissionForSessionResumeTest(emptyRootDir())
            fs.hostDirectorySync.lookupPersistedHandle = { handle to "/stelekit/$graphA" }
            fs.hostDirectorySync.reconnectHostDirectory(graphA)
            assertEquals(HostAccessState.Granted, fs.hostAccessStateFlow.value)
            val db = idbOpenHandleDb()
            idbPutHandle(db, graphB, "not an envelope".toJsString())
            idbPutHandle(db, "$graphB::handle", "stand-in".toJsString())

            fs.switchActiveGraph("/stelekit/$graphB")

            assertEquals(graphB, fs.currentGraphId())
            assertEquals(HostAccessState.PromptNeeded, fs.hostAccessStateFlow.value)
        }
    }

    @Test
    fun reconnectOrPrompt_givesUpOnAHungLookup() = runTest {
        val sync = newSync("g", FakeCacheAccess(), backgroundScope)
        sync.lookupPersistedHandle = { CompletableDeferred<Pair<JsAny, String>?>().await() }
        assertEquals(HostAccessState.PromptNeeded, sync.reconnectOrPrompt("g", timeoutMs = 100))
        assertEquals(HostAccessState.PromptNeeded, sync.hostAccessStateFlow.value)
        assertNull(sync.hostDirHandle)
    }

    // On the real clock: virtual time would fire the timeout while the manual connect is in flight.
    @Test
    fun reconnectOrPrompt_lateTimeoutKeepsAConnectionMadeMeanwhile() = runTest {
        val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val sync = newSync("g", FakeCacheAccess(), testScope)
        sync.lookupPersistedHandle = { CompletableDeferred<Pair<JsAny, String>?>().await() }
        withContext(Dispatchers.Default) {
            val switching = async { sync.reconnectOrPrompt("g", timeoutMs = 2_000) }
            delay(100)
            val handle = withGrantedPermissionForSessionResumeTest(emptyRootDir())
            sync.lookupPersistedHandle = { handle to "/stelekit/g" }
            assertEquals(HostAccessState.Granted, sync.requestHostDirectoryAccess("g"))
            assertEquals(HostAccessState.Granted, switching.await())
        }
        assertEquals(HostAccessState.Granted, sync.hostAccessStateFlow.value)
        testScope.cancel()
    }

    @Test
    fun requestHostDirectoryAccess_keepsPromptState_whenLinkIsUnreadable() = runTest {
        val sync = newSync("g", FakeCacheAccess(), backgroundScope)
        sync.lookupPersistedHandle = { fakeHandleWithPermissionResult("prompt") to "/stelekit/g" }
        sync.reconnectHostDirectory("g")
        sync.lookupPersistedHandle = { error("Saved link unreadable") }
        assertEquals(HostAccessState.PromptNeeded, sync.requestHostDirectoryAccess("g"))
        assertEquals(HostAccessState.PromptNeeded, sync.hostAccessStateFlow.value)
    }

    private fun newSync(
        graphId: String,
        cacheAccess: FakeCacheAccess,
        scope: CoroutineScope,
    ): HostDirectorySync = disconnectedSync(OpfsGraphSlug(graphId), cacheAccess, scope)

    // ── reconnectHostDirectory (Story 2.2.1) ────────────────────────────────────────────────────

    @Test
    fun reconnectHostDirectory_should_ResolveNotApplicable_When_NoHandlePersistedInIndexedDb() = runTest {
        val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val sync = newSync("no-handle-graph", FakeCacheAccess(), testScope)
        sync.lookupPersistedHandle = { null }

        val state = sync.reconnectHostDirectory("no-handle-graph")

        assertEquals(HostAccessState.NotApplicable, state)
        assertEquals(HostAccessState.NotApplicable, sync.hostAccessStateFlow.value)
        assertNull(sync.hostDirHandle)
        testScope.cancel()
    }

    @Test
    fun reconnectHostDirectory_should_ResolvePromptNeeded_When_QueryHandlePermissionReturnsPrompt() = runTest {
        val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val sync = newSync("g", FakeCacheAccess(), testScope)
        val handle = fakeHandleWithPermissionResult("prompt")
        sync.lookupPersistedHandle = { handle to "/stelekit/g" }

        val state = sync.reconnectHostDirectory("g")

        assertEquals(HostAccessState.PromptNeeded, state)
        assertEquals(HostAccessState.PromptNeeded, sync.hostAccessStateFlow.value)
        // No handle set yet — nothing to reconcile against (Story 2.2.1's AC).
        assertNull(sync.hostDirHandle)
        testScope.cancel()
    }

    @Test
    fun reconnectHostDirectory_should_ResolveDenied_When_QueryHandlePermissionReturnsDenied() = runTest {
        val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val sync = newSync("g", FakeCacheAccess(), testScope)
        val handle = fakeHandleWithPermissionResult("denied")
        sync.lookupPersistedHandle = { handle to "/stelekit/g" }

        val state = sync.reconnectHostDirectory("g")

        assertEquals(HostAccessState.Denied, state)
        assertEquals(HostAccessState.Denied, sync.hostAccessStateFlow.value)
        assertNull(sync.hostDirHandle)
        testScope.cancel()
    }

    @Test
    fun reconnectHostDirectory_should_ResolveGrantedWithZeroPrompts_When_QueryHandlePermissionReturnsGranted() = runTest {
        resetRequestPermissionCallCount()
        val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val sync = newSync("g", FakeCacheAccess(), testScope)
        val handle = fakeHandleGrantedCountingRequestPermission()
        sync.lookupPersistedHandle = { handle to "/stelekit/g" }

        val state = sync.reconnectHostDirectory("g")

        assertEquals(HostAccessState.Granted, state)
        assertEquals(HostAccessState.Granted, sync.hostAccessStateFlow.value)
        assertNotNull(sync.hostDirHandle)
        assertEquals("/stelekit/g", sync.hostGraphOpfsPath)
        // Silent resume: queryPermission only, never the prompt-showing requestPermission.
        assertEquals(0, requestPermissionCallCount())
        testScope.cancel()
    }

    // ── requestHostDirectoryAccess (Story 2.2.2) ───────────────────────────────────────────────

    @Test
    fun requestHostDirectoryAccess_should_SetGrantedAndStartSyncLoops_When_UserAllowsNativePrompt() = runTest {
        val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val sync = newSync("g", FakeCacheAccess(), testScope)
        val handle = fakeHandleWithPermissionResult("granted")
        sync.lookupPersistedHandle = { handle to "/stelekit/g" }

        val state = sync.requestHostDirectoryAccess("g")

        assertEquals(HostAccessState.Granted, state)
        assertEquals(HostAccessState.Granted, sync.hostAccessStateFlow.value)
        assertNotNull(sync.hostDirHandle)
        assertEquals("/stelekit/g", sync.hostGraphOpfsPath)
        testScope.cancel()
    }

    // Regression coverage (code-review finding): the test above only asserts state/handle/
    // opfsPath, all of which are set synchronously before the granted branch's `scope.launch {
    // runHostReconciliation(...) }` even starts — a regression that deleted that launch call
    // would leave it green. This test instead uses a walkable `rootDir(...)` fixture (stamped
    // with granted permissions, mirroring HostDirectorySyncReconciliationTest.kt's
    // `withGrantedPermission`) and waits real wall-clock time for the launched, non-blocking
    // reconciliation to land a host-only file in the cache — proof it actually ran, not just that
    // permission was granted.
    @Test
    fun requestHostDirectoryAccess_should_ActuallyRunReconciliation_When_UserAllowsNativePrompt() = runTest {
        val opfsPath = "/stelekit/g"
        val cache = FakeCacheAccess()
        val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val sync = newSync("g", cache, testScope)
        val handle = withGrantedPermissionForSessionResumeTest(
            rootDir(Dir("pages", listOf(TextFile("New.md", "new content")))),
        )
        sync.lookupPersistedHandle = { handle to opfsPath }

        val state = sync.requestHostDirectoryAccess("g")

        // Granted resolves immediately, without waiting on the launched reconciliation — same
        // non-blocking-launch contract reconnectHostDirectory's equivalent test documents.
        assertEquals(HostAccessState.Granted, state)
        assertNotNull(sync.hostDirHandle)

        // Give the launched (scope.launch, non-blocking) reconciliation real wall-clock time to
        // finish before asserting its outcome — it runs on testScope's real Dispatchers.Default.
        withContext(Dispatchers.Default) { delay(300) }

        assertTrue(
            cache.textStore["$opfsPath/pages/New.md"] == "new content",
            "New.md should have landed in the cache — proof runHostReconciliation actually ran, " +
                "not just that permission was requested and granted",
        )
        testScope.cancel()
    }

    @Test
    fun requestHostDirectoryAccess_should_SetDeniedWithoutRetryLoop_When_UserDeclinesNativePrompt() = runTest {
        resetRequestPermissionCallCount()
        val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val sync = newSync("g", FakeCacheAccess(), testScope)
        val handle = fakeHandlePromptThenCountingDeniedRequestPermission()
        sync.lookupPersistedHandle = { handle to "/stelekit/g" }

        val state = sync.requestHostDirectoryAccess("g")

        assertEquals(HostAccessState.Denied, state)
        assertEquals(HostAccessState.Denied, sync.hostAccessStateFlow.value)
        assertNull(sync.hostDirHandle)
        // Exactly one prompt shown by this call — retrying is the user's job (clicking again),
        // never an automatic internal retry loop.
        assertEquals(1, requestPermissionCallCount())
        testScope.cancel()
    }

    // ── storage.persist() fire-and-forget (Story 2.4.1) ────────────────────────────────────────

    @Test
    fun connectHostDirectory_should_CallRequestStoragePersistenceExactlyOnce_When_ConnectSucceeds() = runTest {
        val opfsPath = "/stelekit/g"
        val cache = FakeCacheAccess()
        val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val sync = newSync("g", cache, testScope)

        val originalPersist = stubStoragePersistCounting()
        val originalPicker = stubShowDirectoryPickerToResolveForSessionResumeTest(emptyRootDir())
        try {
            val state = sync.connectHostDirectory(opfsPath)
            assertEquals(HostAccessState.Granted, state)
            // The persist() call is fire-and-forget (scope.launch, real Dispatchers.Default) —
            // give it real wall-clock time to run rather than asserting immediately.
            withContext(Dispatchers.Default) { delay(300) }
            assertEquals(1, storagePersistCallCount())
        } finally {
            restoreStoragePersist(originalPersist)
            restoreShowDirectoryPickerForSessionResumeTest(originalPicker)
        }
        testScope.cancel()
    }

    @Test
    fun connectHostDirectory_should_ResolveGrantedWithoutWaitingOnStoragePersist_When_StoragePersistIsSlowOrDenied() = runTest {
        val opfsPath = "/stelekit/g2"
        val cache = FakeCacheAccess()
        val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val sync = newSync("g2", cache, testScope)

        val originalPersist = stubStoragePersistToHangForever()
        val originalPicker = stubShowDirectoryPickerToResolveForSessionResumeTest(emptyRootDir())
        try {
            // Reaching this assertion at all (without the test hanging/timing out) is the proof:
            // storage.persist()'s never-resolving promise cannot be on connectHostDirectory's
            // await chain.
            val state = sync.connectHostDirectory(opfsPath)
            assertEquals(HostAccessState.Granted, state)
        } finally {
            restoreStoragePersist(originalPersist)
            restoreShowDirectoryPickerForSessionResumeTest(originalPicker)
        }
        testScope.cancel()
    }
}

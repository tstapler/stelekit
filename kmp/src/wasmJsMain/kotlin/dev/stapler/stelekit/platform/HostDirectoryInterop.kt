// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.platform

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.await

// js() calls must be top-level functions in Kotlin/Wasm — not inside a class or companion object.

/**
 * Test-observation hook for the [HostDirectorySync] startup-ordering race fix
 * (buffer-then-flush pattern, see `HostDirectorySync.onHostConflict`/`flushPendingHostConflicts`).
 * Mirrors the buffer's live size onto `window.__stelekit_pending_host_conflicts` so an e2e spec
 * can poll it during boot and observe it rise above zero (conflicts arriving before `App.kt`
 * wires the real callback) and then drop back to zero (the flush replaying them) — the exact
 * sequence the fix guarantees but that boot logs alone don't distinguish from "no conflicts ever
 * buffered."
 */
internal fun mirrorPendingHostConflictCount(count: Int): Unit = js("window.__stelekit_pending_host_conflicts = count")

/**
 * Bytes-aware sibling of [mirrorPendingHostConflictCount] for `HostDirectorySync.onHostBytesConflict`/
 * `flushPendingHostBytesConflicts` (`.md.stek` paranoid-mode `HostOnlyNew` notifications). Kept as
 * a separate `window.__stelekit_pending_host_bytes_conflicts` global rather than folding into the
 * plaintext counter so an e2e spec asserting on one mechanism isn't perturbed by unrelated traffic
 * on the other.
 */
internal fun mirrorPendingHostBytesConflictCount(count: Int): Unit = js("window.__stelekit_pending_host_bytes_conflicts = count")

/**
 * `web-local-folder-livesync` (Epic 1.5) browser interop primitives — IndexedDB
 * `FileSystemDirectoryHandle` persistence, `queryPermission()`/`requestPermission()`, the
 * `FileSystemObserver` construction/observe surface, `File.lastModified`/`size` accessors, the
 * visibility-visible promise (inverse of [jsVisibilityHiddenPromise]), and
 * `navigator.storage.persist()`.
 *
 * Hand-rolled `js()` + `.await()`, matching [OpfsInterop.kt]'s established idiom rather than
 * pulling in an IndexedDB wrapper dependency — see
 * `project_plans/web-local-folder-livesync/decisions/ADR-001-indexeddb-handle-persistence.md`
 * for the rationale.
 */

// ---------------------------------------------------------------------------------------------
// IndexedDB: open the `stelekit-host-handles` database / put / get a handle (Story 1.5.1)
// ---------------------------------------------------------------------------------------------

private const val HOST_HANDLE_DB_NAME = "stelekit-host-handles"
private const val HOST_HANDLE_DB_VERSION = 1

private fun idbOpenPromise(name: String, version: Int): kotlin.js.Promise<JsAny> = js(
    "new Promise(function(res, rej) { var r = indexedDB.open(name, version); r.onupgradeneeded = function(e) { e.target.result.createObjectStore('handles'); }; r.onsuccess = function(e) { res(e.target.result); }; r.onerror = function(e) { rej(e); }; })",
)

private fun idbPutHandlePromise(db: JsAny, key: String, handle: JsAny): kotlin.js.Promise<JsAny> = js(
    "new Promise(function(res, rej) { var tx = db.transaction('handles', 'readwrite'); tx.objectStore('handles').put(handle, key); tx.oncomplete = function() { res(handle); }; tx.onerror = function(e) { rej(e); }; })",
)

private fun idbGetHandlePromise(db: JsAny, key: String): kotlin.js.Promise<JsAny?> = js(
    "new Promise(function(res, rej) { var tx = db.transaction('handles', 'readonly'); var req = tx.objectStore('handles').get(key); req.onsuccess = function() { res(req.result || null); }; req.onerror = function() { rej(req.error || new Error('Saved folder lookup failed')); }; tx.onabort = function() { rej(tx.error || new Error('Saved folder lookup aborted')); }; })",
)

private fun idbDeleteHandlePromise(db: JsAny, key: String): kotlin.js.Promise<JsAny> = js(
    "new Promise(function(res, rej) { var tx = db.transaction('handles', 'readwrite'); tx.objectStore('handles').delete(key); tx.oncomplete = function() { res(true); }; tx.onerror = function(e) { rej(e); }; })",
)

/**
 * Opens (creating on first use) the `stelekit-host-handles` IndexedDB database and its single
 * `handles` object store. Unlike the read/write helpers below, a failure here leaves the caller
 * with nothing usable, so it is logged and rethrown rather than swallowed.
 */
internal suspend fun idbOpenHandleDb(): JsAny = try {
    idbOpenPromise(HOST_HANDLE_DB_NAME, HOST_HANDLE_DB_VERSION).await()
} catch (e: Throwable) {
    println("[SteleKit] IndexedDB open failed for $HOST_HANDLE_DB_NAME: ${e.message}")
    throw e
}

/** Write path — log-and-return on failure, matching [opfsWriteFile]'s convention. */
internal suspend fun idbPutHandle(db: JsAny, key: String, handle: JsAny) {
    try {
        idbPutHandlePromise(db, key, handle).await()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        println("[SteleKit] IndexedDB put failed for key=$key: ${e.message}")
    }
}

/** Read path — null means absent; failures propagate so startup cannot silently lose a link. */
internal suspend fun idbGetHandle(db: JsAny, key: String): JsAny? =
    idbGetHandlePromise(db, key).await()

/**
 * Delete path — log-and-continue on failure, matching [idbPutHandle]'s convention. Used by
 * `HostDirectorySync.unlinkHostDirectory` (Epic 4.1) to remove a graph's persisted handle so a
 * later `reconnectHostDirectory` silent-resume never finds it and re-attaches the detached folder.
 */
internal suspend fun idbDeleteHandle(db: JsAny, key: String) {
    try {
        idbDeleteHandlePromise(db, key).await()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        println("[SteleKit] IndexedDB delete failed for key=$key: ${e.message}")
    }
}

// ---------------------------------------------------------------------------------------------
// Permission query/request (Story 1.5.3) — fail-closed ("denied"), never open
// ---------------------------------------------------------------------------------------------

private fun queryPermissionPromise(handle: JsAny, mode: String): kotlin.js.Promise<JsAny> =
    js("handle.queryPermission({ mode: mode })")

private fun requestPermissionPromise(handle: JsAny, mode: String): kotlin.js.Promise<JsAny> =
    js("handle.requestPermission({ mode: mode })")

internal fun jsStringValue(v: JsAny): String = js("String(v)")

/**
 * `internal` — Epic 2.2's `HostDirectorySync.reconnectHostDirectory`/`requestHostDirectoryAccess`
 * reuse this to decode the JSON-string `HostHandleEnvelope` read back from IndexedDB
 * (`HostDirectorySync.kt`, same package, different file). Named distinctly from this file's own
 * file-private [jsStringValue] (and `OpfsInterop.kt`'s identically-named file-private helper) —
 * `internal` top-level functions are package-visible, so reusing the exact same name would collide
 * with `OpfsInterop.kt`'s helper as a "conflicting overloads" compile error.
 */
internal fun jsAnyToUtf8String(v: JsAny): String = js("String(v)")

internal suspend fun queryHandlePermission(handle: JsAny, mode: String = "readwrite"): String = try {
    jsStringValue(queryPermissionPromise(handle, mode).await())
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    println("[SteleKit] queryPermission failed: ${e.message}")
    "denied"
}

internal fun beginHandlePermissionRequest(handle: JsAny): kotlin.js.Promise<kotlin.js.JsString> = js("""(() => {
    try { return Promise.resolve(handle.requestPermission({mode: 'readwrite'})).catch(() => 'denied'); }
    catch (_) { return Promise.resolve('denied'); }
})()""")

internal suspend fun requestHandlePermission(handle: JsAny, mode: String = "readwrite"): String = try {
    jsStringValue(requestPermissionPromise(handle, mode).await())
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    println("[SteleKit] requestPermission failed: ${e.message}")
    "denied"
}

// ---------------------------------------------------------------------------------------------
// FileSystemObserver construction + observe (Story 1.5.4)
// ---------------------------------------------------------------------------------------------

/** Mirrors [showDirectoryPickerSupported]'s feature-detect idiom. */
internal fun fileSystemObserverSupported(): Boolean = js("typeof FileSystemObserver === 'function'")

internal fun newFileSystemObserver(callback: (JsAny) -> Unit): JsAny =
    js("new FileSystemObserver(function(records) { callback(records); })")

private fun observePromise(observer: JsAny, handle: JsAny, recursive: Boolean): kotlin.js.Promise<JsAny> =
    js("observer.observe(handle, { recursive: recursive })")

internal suspend fun observeHandle(observer: JsAny, handle: JsAny, recursive: Boolean = true) {
    observePromise(observer, handle, recursive).await<JsAny>()
}

/**
 * Stops a previously-started [FileSystemObserver] from delivering further change records.
 * Needed when switching the active graph (`HostDirectorySync.close`) so a still-live observer
 * from the old, now-discarded graph's `HostDirectorySync` instance cannot keep firing callbacks
 * or keep that instance alive via its own captured closure.
 */
internal fun disconnectObserver(observer: JsAny): Unit = js("observer.disconnect()")

internal fun changeRecordType(record: JsAny): String = js("record.type")

private fun changeRecordRelativePathArray(record: JsAny): JsAny = js("record.relativePathComponents")
private fun jsArrayLength(arr: JsAny): Int = js("arr.length | 0")
private fun jsArrayGetString(arr: JsAny, index: Int): String = js("arr[index]")

internal fun changeRecordRelativePath(record: JsAny): List<String> {
    val arr = changeRecordRelativePathArray(record)
    val length = jsArrayLength(arr)
    return (0 until length).map { jsArrayGetString(arr, it) }
}

/**
 * Epic 5.2 (Task 5.2.2b): `FileSystemObserver`'s callback receives `records` as a plain JS array
 * of change-record objects (each shaped for [changeRecordType]/[changeRecordRelativePath]) — these
 * two accessors let [HostDirectorySync.handleObserverRecords] iterate that array the same
 * `arr.length`/`arr[index]` way [jsArrayLength]/[jsArrayGetString] already do for a
 * `relativePathComponents` array, just returning `JsAny` (a record) instead of `String`.
 */
internal fun jsRecordsLength(records: JsAny): Int = js("records.length | 0")
internal fun jsRecordsGet(records: JsAny, index: Int): JsAny = js("records[index]")

// ---------------------------------------------------------------------------------------------
// File.lastModified / size, and the visibility-visible promise (Story 1.5.5)
// ---------------------------------------------------------------------------------------------

internal fun fileLastModified(file: JsAny): Long = js("BigInt(file.lastModified)")
internal fun fileSize(file: JsAny): Long = js("BigInt(file.size)")

/**
 * Resolves to `null` the instant `document.visibilityState` becomes `"visible"` (tab regains
 * focus) — the inverse of [jsVisibilityHiddenPromise]. In environments with no `document` (e.g.
 * some test runners) the returned promise simply never resolves — a safe no-op, not a crash.
 */
internal fun jsVisibilityVisiblePromise(): kotlin.js.Promise<JsAny?> = js(
    """
    (function() {
        return new Promise(function(resolve) {
            if (typeof document === 'undefined' || typeof document.addEventListener !== 'function') {
                return;
            }
            function handler() {
                if (document.visibilityState === 'visible') {
                    document.removeEventListener('visibilitychange', handler);
                    resolve(null);
                }
            }
            document.addEventListener('visibilitychange', handler);
        });
    })()
    """,
)

// ---------------------------------------------------------------------------------------------
// navigator.storage.persist() (Story 1.5.6) — best-effort, never throws, never blocks the caller
// ---------------------------------------------------------------------------------------------

/** Mirrors [showDirectoryPickerSupported]'s feature-detect idiom. */
private fun storagePersistSupported(): Boolean =
    js("typeof navigator.storage !== 'undefined' && typeof navigator.storage.persist === 'function'")

private fun jsStoragePersistPromise(): kotlin.js.Promise<JsAny> = js("navigator.storage.persist()")
private fun jsBooleanValue(v: JsAny): Boolean = js("v === true")

/**
 * Best-effort request that the origin's storage not be LRU-evicted under pressure. Returns the
 * browser's actual grant decision (`true`/`false`), or `false` if the Storage API isn't
 * supported at all, or `false` (never throws) if the underlying call rejects.
 */
internal suspend fun requestStoragePersistence(): Boolean {
    if (!storagePersistSupported()) return false
    return try {
        jsBooleanValue(jsStoragePersistPromise().await())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        println("[SteleKit] storage.persist() request failed: ${e.message}")
        false
    }
}

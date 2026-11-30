// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.projectbridge

import arrow.core.Either
import arrow.core.left
import arrow.core.right
import dev.stapler.stelekit.error.DomainError
import dev.stapler.stelekit.logging.Logger
import dev.stapler.stelekit.platform.AtomicFileWriter
import dev.stapler.stelekit.platform.AtomicWriteMode
import dev.stapler.stelekit.platform.FileSystem
import dev.stapler.stelekit.platform.SketchWriterLease
import dev.stapler.stelekit.platform.SketchWriterLeaseState
import dev.stapler.stelekit.platform.V2StorageStatus
import dev.stapler.stelekit.platform.isReady
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import dev.stapler.stelekit.util.ContentHasher
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** What reading one project's sidecar directory found. */
sealed interface SidecarRead {
    /** This platform cannot write the sidecar safely (wasmJs, iOS): the project stays device-local. */
    data object Unavailable : SidecarRead
    data object Absent : SidecarRead
    data class Corrupt(val reason: CorruptReason, val path: String) : SidecarRead
    data class Present(val files: Map<String, ByteArray>) : SidecarRead
}

sealed interface SidecarWriteOutcome {
    data object Written : SidecarWriteOutcome
    data object Unavailable : SidecarWriteOutcome

    /** A git sync or merge is in flight; the files are queued and flushed on the next trigger. */
    data object Deferred : SidecarWriteOutcome
    data class Failed(val error: DomainError) : SidecarWriteOutcome

    /**
     * An opaque (v2) sheet file on disk no longer has the sha the caller planned against, so another writer changed it.
     * Nothing was written; the caller re-reads and re-plans.
     */
    data object StaleOpaque : SidecarWriteOutcome
}

/** The sheet-file half of [ProjectSidecarStore]: v1 backups, v2 sheet files, conflict copies and their retention. */
interface SidecarSheetFileStore {
    /**
     * Keeps the pre-conversion sheet [bytes] as `<slug>/backup/<sheetUuid>.v1.json` (temp+rename, then a read-back
     * sha check). An existing backup is never overwritten: different bytes (a sheet converted again after a restore and
     * edits) become `<sheetUuid>.v1.<n>.json`, identical bytes reuse the existing file. `backup/` is invisible to [read].
     */
    suspend fun writeBackup(slug: String, sheetUuid: String, bytes: ByteArray): Either<DomainError, String>

    /** The newest v1 sheet kept by [writeBackup]; null when absent, the uuid is unsafe or the platform cannot store it. */
    suspend fun readBackup(slug: String, sheetUuid: String): ByteArray?

    /**
     * Keeps the v2 sheet [bytes] a restore is about to replace as `<slug>/backup/<sheetUuid>.v2-before-restore.json`
     * (temp+rename, read-back checked). It is the only copy of that work, so a later restore with different bytes keeps it
     * as `<sheetUuid>.v2-before-restore.<n>.json` instead of replacing it. Refused without the writer lease.
     */
    suspend fun writeV2BeforeRestore(slug: String, sheetUuid: String, bytes: ByteArray): Either<DomainError, String>

    /**
     * Deletes the v1 backups in this project's `backup/` (the "Delete backups" action) and returns how many were deleted. The
     * `*.v2-before-restore*.json` copies stay: they are the only copy of new-editor work. Refused without the writer lease.
     */
    suspend fun deleteBackups(slug: String): Either<DomainError, Int>

    /**
     * Keeps a v2 sheet scene the saver could not write as `<slug>/conflicts/<sheetUuid>.v2.conflict-<hash8>.json`.
     * Unrelated to [writeConflict] (the reconciler's model copy at the slug root). Invisible to [read] and the hash.
     */
    suspend fun writeSheetConflictCopy(slug: String, sheetUuid: String, bytes: ByteArray): Either<DomainError, String>

    /**
     * Prunes `conflicts/` copies of [sheetUuid] per [RetentionPolicy] (newest kept, [unresolved] file names never
     * deleted); returns how many were deleted. `backup/` is never pruned.
     */
    suspend fun pruneConflictCopies(slug: String, sheetUuid: String, unresolved: Set<String>): Either<DomainError, Int>

    /** File counts and bytes held by this project's `backup/` and `conflicts/` (for Settings; Task 6.2.6c). */
    suspend fun retentionSize(slug: String): RetentionPolicy.Size

    /** Deletes `sheets/<sheetUuid>.v2.json`; the only way a schema-2 file is removed (converter cleanup, restore). */
    suspend fun deleteV2Sheet(slug: String, sheetUuid: String): Either<DomainError, Unit>

    /**
     * Reads `sheets/<sheetUuid>.v2.json` whether or not the model references it (the converter's staged file, which
     * [read] never opens); null when it is absent, the uuid is unsafe or the platform cannot store it.
     */
    suspend fun readV2SheetFile(slug: String, sheetUuid: String): ByteArray?
}

/**
 * The in-graph sidecar bundle of each sketch project, under `assets/stelekit-sketch/<slug>/`. Sidecar files are
 * assets, not pages: they are written here, never through `GraphWriter`.
 */
interface ProjectSidecarStore : SidecarSheetFileStore {
    suspend fun read(slug: String): SidecarRead

    /**
     * Reads ONLY `project-model.json` (one file, no `sheets/` listing, no sheet file): `Present` holds just the model
     * entry. The `NewSketchProject` predicate uses it to resolve each sheet's file name without reading 500 sheets.
     */
    suspend fun readModel(slug: String): SidecarRead

    /**
     * The first [maxBytes] bytes of the sidecar file [relPath] (a path the model's `sheetRef` names, relative to the
     * project directory); null when it is absent, unreadable, unsafe or the platform cannot store it. No whole-file read.
     */
    suspend fun readSheetPrefix(slug: String, relPath: String, maxBytes: Int): ByteArray?

    /** True when this platform can write the sidecar safely right now: atomic writes work and the storage status is ready. */
    fun isAvailable(): Boolean

    /** The platform's raw storage status (`Checking` while a browser probes), before the atomic-write check of [isAvailable]. */
    fun storageStatus(): V2StorageStatus

    /**
     * Writes [files]. [opaque] maps each v2 sheet path to the sha the caller planned against: those paths are never
     * replaced or deleted here, and a mismatch with the bytes on disk (checked under the store mutex, and again when a
     * parked write is replayed) writes nothing and returns [SidecarWriteOutcome.StaleOpaque].
     */
    suspend fun write(slug: String, files: Map<String, ByteArray>, opaque: Map<String, String> = emptyMap()): SidecarWriteOutcome

    /** Like [write] but never parks: while a git sync is in flight it returns [SidecarWriteOutcome.Deferred] and keeps nothing. */
    suspend fun writeNow(slug: String, files: Map<String, ByteArray>, opaque: Map<String, String> = emptyMap()): SidecarWriteOutcome

    /** Keeps [files] (the local state) beside a sidecar the reconcile would not overwrite; returns the path. */
    suspend fun writeConflict(slug: String, files: Map<String, ByteArray>): Either<DomainError, String>

    /** Stores a picked YAML source's content as `sources/yaml-<hash8>.yaml`; no path or filename is kept. */
    suspend fun writeSourceSnapshot(slug: String, hash8: String, bytes: ByteArray): SidecarWriteOutcome

    /** The stored YAML snapshot named by [hash8], or null when absent or unavailable on this platform. */
    suspend fun readSourceSnapshot(slug: String, hash8: String): ByteArray?

    /** Writes queued bundles once the git sync is idle; returns how many were written. */
    suspend fun flushPending(): Int

    /** Slugs that have a sidecar directory in the graph. */
    suspend fun slugsOnDisk(): List<String>

    /** File names directly under the project's `sheets/` directory, sorted; no file is opened. Empty when none or unavailable. */
    suspend fun listSheetFiles(slug: String): List<String> = emptyList()

    /**
     * Deletes every file of the project's directory (model, sheets, v1 and v2 backups, conflict copies, sources, preview) and any
     * parked write, and returns how many files went. Root files go first, the model among them, so a half-finished delete is never
     * importable; the empty folders stay (the reconciler skips a folder with no model). Refused without the writer lease.
     */
    suspend fun deleteProject(slug: String): Either<DomainError, Int> = 0.right()
}

/** [ProjectSidecarStore] over [FileSystem] with temp-and-rename writes; its own mutex, not `GraphWriteLock` (JSON, not markdown). */
class FileProjectSidecarStore private constructor(
    private val core: SidecarCore,
    private val isGitSyncBusy: () -> Boolean,
) : ProjectSidecarStore, SidecarSheetFileStore by SidecarSheetFiles(core) {
    constructor(
        fs: FileSystem,
        graphRoot: String,
        writer: AtomicFileWriter,
        lease: SketchWriterLease,
        isGitSyncBusy: () -> Boolean,
    ) : this(SidecarCore(fs, graphRoot, writer, lease), isGitSyncBusy)

    private val fs = core.fs
    private val lease = core.lease
    private val mutex = core.mutex
    private val gate = core.gate
    private val disk = core.disk

    /** [epoch] is the lease epoch at park time: a bundle is never replayed under a later epoch (D-150). */
    private class PendingWrite(val files: Map<String, ByteArray>, val opaque: Map<String, String>, val epoch: Long)

    private val pending = LinkedHashMap<String, PendingWrite>()
    private val logger = Logger("ProjectSidecarStore")

    /** How many parked writes were dropped as stale or superseded since this store was created (diagnostics and tests). */
    var staleOpaqueDropped = 0
        private set

    /** How many parked bundles became conflict copies because the lease epoch moved (diagnostics and tests). */
    var staleBundlesKept = 0
        private set

    override suspend fun read(slug: String): SidecarRead = mutex.withLock {
        if (disk.unavailable()) return SidecarRead.Unavailable
        disk.readBundle(slug)
    }

    override suspend fun readModel(slug: String): SidecarRead = mutex.withLock {
        if (disk.unavailable()) return SidecarRead.Unavailable
        val modelPath = "${disk.dir(slug)}/${SidecarCodec.MODEL_PATH}"
        val model = fs.readFileBytes(modelPath) ?: return SidecarRead.Absent
        when (val state = SidecarClassifier.classifyJson(model, SidecarFileKind.Model)) {
            SidecarFileState.Absent -> SidecarRead.Corrupt(CorruptReason.Truncated, modelPath)
            is SidecarFileState.Corrupt -> SidecarRead.Corrupt(state.reason, modelPath)
            is SidecarFileState.Valid -> SidecarRead.Present(mapOf(SidecarCodec.MODEL_PATH to state.bytes))
        }
    }

    override suspend fun readSheetPrefix(slug: String, relPath: String, maxBytes: Int): ByteArray? = mutex.withLock {
        if (disk.unavailable() || !SidecarDisk.isSheetPath(relPath)) null else fs.readFilePrefix("${disk.dir(slug)}/$relPath", maxBytes)
    }

    override fun isAvailable(): Boolean = fs.storageStatus.isReady && !disk.unavailable()

    override fun storageStatus(): V2StorageStatus = fs.storageStatus

    override suspend fun write(slug: String, files: Map<String, ByteArray>, opaque: Map<String, String>): SidecarWriteOutcome = mutex.withLock {
        // The lease check is first: a parked write skips every later check, so it must not be parked without the lease.
        if (!gate.held()) return SidecarWriteOutcome.Failed(gate.refusal(disk.dir(slug)))
        if (disk.unavailable()) return SidecarWriteOutcome.Unavailable
        if (isGitSyncBusy()) {
            // A bundle held from an earlier epoch is kept before a new one takes its slot. If it cannot be, refuse
            // the new write: its content is still in the database, the held bundle's is nowhere else.
            val held = pending[slug]
            if (held != null && held.epoch != lease.epoch && !keepIfStale(slug, held)) {
                return SidecarWriteOutcome.Failed(DomainError.FileSystemError.WriteFailed(disk.dir(slug), "an older parked write is not saved yet"))
            }
            pending[slug] = PendingWrite(files, opaque, lease.epoch)
            return SidecarWriteOutcome.Deferred
        }
        writeSuperseding(slug, files, opaque)
    }

    override suspend fun writeNow(slug: String, files: Map<String, ByteArray>, opaque: Map<String, String>): SidecarWriteOutcome = mutex.withLock {
        if (!gate.held()) return SidecarWriteOutcome.Failed(gate.refusal(disk.dir(slug)))
        if (disk.unavailable()) return SidecarWriteOutcome.Unavailable
        if (isGitSyncBusy()) return SidecarWriteOutcome.Deferred
        writeSuperseding(slug, files, opaque)
    }

    /** A direct write replaces what was parked for [slug]; replaying the older intent later would revert it. */
    private fun writeSuperseding(slug: String, files: Map<String, ByteArray>, opaque: Map<String, String>): SidecarWriteOutcome {
        val outcome = disk.writeBundle(slug, files, opaque)
        // A bundle from an earlier lease epoch stays: flushPending keeps it as a conflict copy.
        if (outcome == SidecarWriteOutcome.Written && pending[slug]?.epoch == lease.epoch) {
            pending.remove(slug)
            staleOpaqueDropped++
        }
        return outcome
    }

    /**
     * A parked write is an intent built from the model it read: it is stale when an opaque file changed or when the
     * model on disk now names a different sheet set or file (a conversion or restore flipped one, or a sheet was added),
     * so a replay can never revert that flip, drop a new sheet or delete a v2 file.
     */
    private fun parkedIsStale(slug: String, parked: PendingWrite): Boolean {
        if (disk.opaqueChanged(slug, parked.opaque)) return true
        val parkedModel = parked.files[SidecarCodec.MODEL_PATH]?.let { ModelSheetRefs.sheetFiles(it) } ?: return false
        val diskModel = fs.readFileBytes("${disk.dir(slug)}/${SidecarCodec.MODEL_PATH}")?.let { ModelSheetRefs.sheetFiles(it) } ?: return false
        // Any difference in the sheet set counts: a sheet added since would be dropped from the model by the replay.
        return parkedModel != diskModel
    }

    override suspend fun writeConflict(slug: String, files: Map<String, ByteArray>): Either<DomainError, String> = mutex.withLock {
        if (!gate.held()) return gate.refusal(disk.dir(slug)).left()
        disk.writeConflictCopy(slug, files)
    }

    override suspend fun writeSourceSnapshot(slug: String, hash8: String, bytes: ByteArray): SidecarWriteOutcome = mutex.withLock {
        if (!gate.held()) return SidecarWriteOutcome.Failed(gate.refusal("${disk.dir(slug)}/sources"))
        if (disk.unavailable()) return SidecarWriteOutcome.Unavailable
        if (isGitSyncBusy()) return SidecarWriteOutcome.Deferred
        val d = "${disk.dir(slug)}/sources"
        fs.createDirectory(disk.root())
        fs.createDirectory(disk.dir(slug))
        fs.createDirectory(d)
        disk.replace("$d/yaml-$hash8.yaml", bytes)?.let { return SidecarWriteOutcome.Failed(it) }
        SidecarWriteOutcome.Written
    }

    override suspend fun readSourceSnapshot(slug: String, hash8: String): ByteArray? = mutex.withLock {
        if (disk.unavailable() || !YamlSourceEntry.isValidHash(hash8)) null else fs.readFileBytesSuspend("${disk.dir(slug)}/sources/yaml-$hash8.yaml")
    }

    override suspend fun flushPending(): Int = mutex.withLock {
        if (pending.isEmpty() || !gate.held()) return 0
        if (isGitSyncBusy() || disk.unavailable()) return 0
        // The pairs, not the live entries, which Kotlin/Wasm rejects once the map changes. An entry leaves
        // `pending` only once handled, so a throw or a failed write keeps it and those after it.
        var written = 0
        for ((slug, parked) in pending.toList()) {
            try {
                if (replay(slug, parked)) written++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The entry stays queued; one that keeps failing must not stop the others or the reconcile.
                logger.error("parked write for $slug could not be replayed", e)
            }
        }
        written
    }

    /** Handles one parked write, removing it once handled. True when it reached disk. Call under [mutex]. */
    private fun replay(slug: String, parked: PendingWrite): Boolean {
        // Lost and re-acquired since it was parked: the sidecar root was reloaded, so replaying would overwrite newer files.
        if (parked.epoch != lease.epoch) {
            keepIfStale(slug, parked)
            return false
        }
        // A parked write is an intent, not a byte map: a stale one is dropped and the reconciler re-plans.
        if (parkedIsStale(slug, parked)) {
            pending.remove(slug)
            staleOpaqueDropped++
            return false
        }
        val outcome = disk.writeBundle(slug, parked.files, parked.opaque)
        if (outcome == SidecarWriteOutcome.Written || outcome == SidecarWriteOutcome.StaleOpaque) pending.remove(slug)
        if (outcome == SidecarWriteOutcome.StaleOpaque) staleOpaqueDropped++
        return outcome == SidecarWriteOutcome.Written
    }

    /** Saves a stale-epoch bundle as conflict copies and drops it; false (still queued) when a copy failed. */
    private fun keepIfStale(slug: String, parked: PendingWrite): Boolean {
        if (!disk.keepStaleBundle(slug, parked.files)) return false
        pending.remove(slug)
        staleBundlesKept++
        return true
    }

    override suspend fun slugsOnDisk(): List<String> = mutex.withLock {
        if (disk.unavailable()) emptyList() else fs.listDirectories(disk.root()).sorted()
    }

    override suspend fun listSheetFiles(slug: String): List<String> = mutex.withLock {
        if (disk.unavailable()) emptyList() else fs.listFiles("${disk.dir(slug)}/${SidecarCodec.SHEETS_DIR}").sorted()
    }

    override suspend fun deleteProject(slug: String): Either<DomainError, Int> = mutex.withLock {
        val dir = disk.dir(slug)
        if (!gate.held()) return gate.refusal(dir).left()
        if (disk.unavailable()) return DomainError.FileSystemError.AtomicWriteUnsupported(dir).left()
        if (!SAFE_SEGMENT.matches(slug)) return DomainError.FileSystemError.WriteFailed(dir, "unsafe project slug").left()
        pending.remove(slug)
        var deleted = 0
        var failedPath: String? = null
        fun sweep(path: String) {
            for (name in fs.listFiles(path)) {
                val file = "$path/$name"
                if (fs.deleteFile(file)) deleted++ else if (failedPath == null) failedPath = file
            }
        }
        // Only the folders the store itself creates: a link or foreign folder inside the project folder is never entered.
        sweep(dir)
        for (child in fs.listDirectories(dir)) if (child in PROJECT_SUBDIRS) sweep("$dir/$child")
        failedPath?.let { return DomainError.FileSystemError.WriteFailed(it, "delete failed").left() }
        deleted.right()
    }

    companion object {
        private val PROJECT_SUBDIRS = setOf(SidecarCodec.SHEETS_DIR, BACKUP_DIR, CONFLICTS_DIR, "sources", "exports")
        const val ROOT_DIR = "assets/stelekit-sketch"
        const val IGNORE_RULE = "assets/stelekit-sketch/**/*.tmp"
        const val HASH8 = 8
        const val BACKUP_DIR = "backup"
        const val CONFLICTS_DIR = "conflicts"
    }
}

/** What the store and its collaborators share: the file system, the one mutex, the lease gate and the disk layout. */
internal class SidecarCore(
    val fs: FileSystem,
    graphRoot: String,
    writer: AtomicFileWriter,
    val lease: SketchWriterLease,
) {
    val mutex = Mutex()
    val gate = LeaseGate(lease)
    val disk = SidecarDisk(fs, graphRoot, writer)
}

/** Backups, v2 sheet files and conflict copies of [FileProjectSidecarStore], under its mutex. */
internal class SidecarSheetFiles(core: SidecarCore) : SidecarSheetFileStore {
    private val fs = core.fs
    private val mutex = core.mutex
    private val gate = core.gate
    private val disk = core.disk
    private val backups = SidecarBackupFiles(fs) { path, bytes -> disk.writeVerified(path, bytes) }

    override suspend fun writeBackup(slug: String, sheetUuid: String, bytes: ByteArray): Either<DomainError, String> = mutex.withLock {
        val path = "${disk.dir(slug)}/${FileProjectSidecarStore.BACKUP_DIR}/$sheetUuid.v1.json"
        if (!gate.held()) return gate.refusal(path).left()
        if (disk.unavailable()) return DomainError.FileSystemError.AtomicWriteUnsupported(path).left()
        if (!SAFE_SEGMENT.matches(sheetUuid)) return DomainError.FileSystemError.WriteFailed(path, "unsafe sheet uuid").left()
        backups.keep(backupDir(slug), sheetUuid, SidecarBackupFiles.V1, bytes)
    }

    override suspend fun readBackup(slug: String, sheetUuid: String): ByteArray? = mutex.withLock {
        if (disk.unavailable() || !SAFE_SEGMENT.matches(sheetUuid)) null else backups.latest(backupDir(slug), sheetUuid, SidecarBackupFiles.V1)
    }

    override suspend fun writeV2BeforeRestore(slug: String, sheetUuid: String, bytes: ByteArray): Either<DomainError, String> = mutex.withLock {
        val path = "${backupDir(slug)}/$sheetUuid.v2-before-restore.json"
        if (!gate.held()) return gate.refusal(path).left()
        if (disk.unavailable()) return DomainError.FileSystemError.AtomicWriteUnsupported(path).left()
        if (!SAFE_SEGMENT.matches(sheetUuid)) return DomainError.FileSystemError.WriteFailed(path, "unsafe sheet uuid").left()
        backups.keep(backupDir(slug), sheetUuid, SidecarBackupFiles.V2_BEFORE_RESTORE, bytes)
    }

    override suspend fun deleteBackups(slug: String): Either<DomainError, Int> = mutex.withLock {
        val dir = backupDir(slug)
        if (!gate.held()) return gate.refusal(dir).left()
        if (disk.unavailable()) return DomainError.FileSystemError.AtomicWriteUnsupported(dir).left()
        backups.deleteV1(dir)
    }

    private fun backupDir(slug: String) = "${disk.dir(slug)}/${FileProjectSidecarStore.BACKUP_DIR}"

    override suspend fun writeSheetConflictCopy(slug: String, sheetUuid: String, bytes: ByteArray): Either<DomainError, String> = mutex.withLock {
        val path = "${disk.dir(slug)}/${FileProjectSidecarStore.CONFLICTS_DIR}/$sheetUuid.v2.conflict-${ContentHasher.sha256(bytes).take(FileProjectSidecarStore.HASH8)}.json"
        if (!gate.held()) return gate.refusal(path).left()
        disk.writeSheetCopy(sheetUuid, bytes, path)
    }

    override suspend fun pruneConflictCopies(slug: String, sheetUuid: String, unresolved: Set<String>): Either<DomainError, Int> = mutex.withLock {
        val dir = "${disk.dir(slug)}/${FileProjectSidecarStore.CONFLICTS_DIR}"
        if (!gate.held()) return gate.refusal(dir).left()
        if (disk.unavailable()) return DomainError.FileSystemError.AtomicWriteUnsupported(dir).left()
        if (!SAFE_SEGMENT.matches(sheetUuid)) return DomainError.FileSystemError.WriteFailed(dir, "unsafe sheet uuid").left()
        val copies = fs.listFiles(dir).filter { RetentionPolicy.sheetOfConflictCopy(it) == sheetUuid }
            .map { RetentionPolicy.ConflictCopy(it, fs.getLastModifiedTime("$dir/$it") ?: 0L) }
        var deleted = 0
        for (name in RetentionPolicy.conflictCopiesToPrune(copies, unresolved)) {
            if (!fs.deleteFile("$dir/$name")) return DomainError.FileSystemError.WriteFailed("$dir/$name", "delete failed").left()
            deleted++
        }
        deleted.right()
    }

    override suspend fun retentionSize(slug: String): RetentionPolicy.Size = mutex.withLock {
        if (disk.unavailable()) return RetentionPolicy.Size(0, 0, 0, 0)
        fun measure(sub: String): Pair<Int, Long> {
            val dir = "${disk.dir(slug)}/$sub"
            val names = fs.listFiles(dir)
            return names.size to names.sumOf { fs.getFileSize("$dir/$it") ?: 0L }
        }
        val (bf, bb) = measure(FileProjectSidecarStore.BACKUP_DIR)
        val (cf, cb) = measure(FileProjectSidecarStore.CONFLICTS_DIR)
        RetentionPolicy.Size(bf, bb, cf, cb)
    }

    override suspend fun deleteV2Sheet(slug: String, sheetUuid: String): Either<DomainError, Unit> = mutex.withLock {
        val path = "${disk.dir(slug)}/${SidecarCodec.SHEETS_DIR}/$sheetUuid.v2.json"
        if (!gate.held()) return gate.refusal(path).left()
        if (disk.unavailable()) return DomainError.FileSystemError.AtomicWriteUnsupported(path).left()
        if (!SAFE_SEGMENT.matches(sheetUuid)) return DomainError.FileSystemError.WriteFailed(path, "unsafe sheet uuid").left()
        if (fs.fileExists(path) && !fs.deleteFile(path)) return DomainError.FileSystemError.WriteFailed(path, "delete failed").left()
        Unit.right()
    }

    override suspend fun readV2SheetFile(slug: String, sheetUuid: String): ByteArray? = mutex.withLock {
        if (disk.unavailable() || !SAFE_SEGMENT.matches(sheetUuid)) null
        else fs.readFileBytes("${disk.dir(slug)}/${SidecarCodec.SHEETS_DIR}/$sheetUuid.v2.json")
    }
}

/** The writer-lease check of [FileProjectSidecarStore]: whether this process may write, and the typed refusal otherwise. */
internal class LeaseGate(private val lease: SketchWriterLease) {
    fun held() = lease.state.value == SketchWriterLeaseState.Held
    fun refusal(path: String) = DomainError.FileSystemError.WriterLeaseNotHeld(path)
}

private val SAFE_SEGMENT = Regex("[A-Za-z0-9][A-Za-z0-9_-]*")

/** Reads the sheet references out of a project model's JSON; pure, no I/O. */
internal object ModelSheetRefs {
    /**
     * Sorted relative paths of the sheet files [modelBytes] references. A `file` that is not the rule path of its
     * uuid (`sheets/<uuid>.json` or `sheets/<uuid>.v2.json`), or a uuid that is not one path segment, yields null:
     * no arbitrary path is read from git-synced input.
     */
    fun referencedSheetPaths(modelBytes: ByteArray): List<String>? {
        return try {
            val refs = Json.parseToJsonElement(modelBytes.decodeToString()).jsonObject["sheets"]?.jsonArray.orEmpty()
            refs.map { ref ->
                val o = ref.jsonObject
                val uuid = o.getValue("uuid").jsonPrimitive.content
                if (!SAFE_SEGMENT.matches(uuid)) return null
                val default = "${SidecarCodec.SHEETS_DIR}/$uuid.json"
                val file = o["file"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.content ?: default
                if (file != default && file != "${SidecarCodec.SHEETS_DIR}/$uuid.v2.json") return null
                file
            }.distinct().sorted()
        } catch (_: Exception) {
            null
        }
    }

    /** uuid to referenced sheet file (rule default when no `file`), or null when [modelBytes] is not a model. */
    fun sheetFiles(modelBytes: ByteArray): Map<String, String>? = try {
        Json.parseToJsonElement(modelBytes.decodeToString()).jsonObject["sheets"]?.jsonArray.orEmpty().associate { ref ->
            val o = ref.jsonObject
            val uuid = o.getValue("uuid").jsonPrimitive.content
            uuid to (o["file"]?.takeIf { it !is JsonNull }?.jsonPrimitive?.content ?: "${SidecarCodec.SHEETS_DIR}/$uuid.json")
        }
    } catch (_: Exception) {
        null
    }
}

/** File-level operations of [FileProjectSidecarStore]: path layout, temp-and-rename writes, the `.gitignore` rule. */
internal class SidecarDisk(private val fs: FileSystem, private val graphRoot: String, private val writer: AtomicFileWriter) {
    fun root() = "${graphRoot.trimEnd('/')}/${FileProjectSidecarStore.ROOT_DIR}"
    fun dir(slug: String) = "${root()}/$slug"
    fun unavailable() = writer.mode(root()) == AtomicWriteMode.UNSUPPORTED

    /**
     * Reads the model first and then ONLY the sheet files it references. A file under `sheets/` that no `sheetRef`
     * names (a staged `.v2.json`, a leftover) is never opened or classified, so it cannot make the project Corrupt
     * or enter `files` and `bundleHash`; `backup/` and `conflicts/` are never listed.
     */
    fun readBundle(slug: String): SidecarRead {
        val d = dir(slug)
        writer.recoverInterrupted(d)
        writer.recoverInterrupted("$d/${SidecarCodec.SHEETS_DIR}")
        val modelPath = "$d/${SidecarCodec.MODEL_PATH}"
        val model = fs.readFileBytes(modelPath)
        // A model deleted by a torn replace (crash between delete and rename) is Absent: the database restores it.
        if (model == null) return SidecarRead.Absent
        val files = linkedMapOf<String, ByteArray>()
        when (val state = SidecarClassifier.classifyJson(model, SidecarFileKind.Model)) {
            SidecarFileState.Absent -> return SidecarRead.Corrupt(CorruptReason.Truncated, modelPath)
            is SidecarFileState.Corrupt -> return SidecarRead.Corrupt(state.reason, modelPath)
            is SidecarFileState.Valid -> files[SidecarCodec.MODEL_PATH] = state.bytes
        }
        val sheetPaths = ModelSheetRefs.referencedSheetPaths(model) ?: return SidecarRead.Corrupt(CorruptReason.InvalidJson, modelPath)
        for (rel in sheetPaths) {
            val abs = "$d/$rel"
            when (val state = SidecarClassifier.classifyJson(fs.readFileBytes(abs), SidecarFileKind.Sheet)) {
                SidecarFileState.Absent -> return SidecarRead.Corrupt(CorruptReason.Truncated, abs)
                is SidecarFileState.Corrupt -> return SidecarRead.Corrupt(state.reason, abs)
                is SidecarFileState.Valid -> files[rel] = state.bytes
            }
        }
        return SidecarRead.Present(files)
    }

    fun writeBundle(slug: String, files: Map<String, ByteArray>, opaque: Map<String, String> = emptyMap()): SidecarWriteOutcome {
        if (opaqueChanged(slug, opaque)) return SidecarWriteOutcome.StaleOpaque
        val d = dir(slug)
        ensureIgnoreRule()?.let { return SidecarWriteOutcome.Failed(it) }
        fs.createDirectory(root())
        fs.createDirectory(d)
        fs.createDirectory("$d/${SidecarCodec.SHEETS_DIR}")
        // Sheets first, the model last: it names each sheet's hash, so a torn bundle reads as Corrupt, never as valid.
        val ordered = files.entries.filter { it.key !in opaque }.sortedBy { it.key == SidecarCodec.MODEL_PATH }
        for ((rel, bytes) in ordered) {
            val err = replace("$d/$rel", bytes)
            if (err != null) return SidecarWriteOutcome.Failed(err)
        }
        // Only unreferenced schema-1 files are swept. A schema-2 file (incl. a staged `<uuid>.v2.json`), a newer or an
        // unparseable one is left alone: deleteV2Sheet is the only remover. `backup/` and `conflicts/` are never touched.
        for (name in fs.listFiles("$d/${SidecarCodec.SHEETS_DIR}").filter { it.endsWith(".json") }) {
            val rel = "${SidecarCodec.SHEETS_DIR}/$name"
            if (rel in files || rel in opaque) continue
            val path = "$d/${SidecarCodec.SHEETS_DIR}/$name"
            if (SidecarClassifier.schemaOf(fs.readFileBytes(path)) == 1L) fs.deleteFile(path)
        }
        return SidecarWriteOutcome.Written
    }

    fun writeConflictCopy(slug: String, files: Map<String, ByteArray>): Either<DomainError, String> {
        if (unavailable()) return DomainError.FileSystemError.AtomicWriteUnsupported(dir(slug)).left()
        val model = files[SidecarCodec.MODEL_PATH]
            ?: return DomainError.FileSystemError.WriteFailed(dir(slug), "no local model to keep").left()
        val path = "${dir(slug)}/project-model.conflict-${SidecarCodec.bundleHash(files).take(FileProjectSidecarStore.HASH8)}.json"
        fs.createDirectory(dir(slug))
        replace(path, model)?.let { return it.left() }
        return path.right()
    }

    fun writeSheetCopy(sheetUuid: String, bytes: ByteArray, path: String): Either<DomainError, String> {
        if (unavailable()) return DomainError.FileSystemError.AtomicWriteUnsupported(path).left()
        if (!SAFE_SEGMENT.matches(sheetUuid)) return DomainError.FileSystemError.WriteFailed(path, "unsafe sheet uuid").left()
        writeVerified(path, bytes)?.let { return it.left() }
        return path.right()
    }

    /**
     * Keeps what a stale parked bundle carried beside the project (never replaces a live file); the lease owner
     * re-plans. False when any part could not be written, so the caller still holds the bundle.
     */
    fun keepStaleBundle(slug: String, files: Map<String, ByteArray>): Boolean {
        var kept = SidecarCodec.MODEL_PATH !in files || writeConflictCopy(slug, files).isRight()
        for ((rel, bytes) in files) {
            if (!isSheetPath(rel)) continue
            val uuid = rel.removePrefix("${SidecarCodec.SHEETS_DIR}/").removeSuffix(".json").removeSuffix(".v2")
            val path = "${dir(slug)}/${FileProjectSidecarStore.CONFLICTS_DIR}/$uuid.v2.conflict-${ContentHasher.sha256(bytes).take(FileProjectSidecarStore.HASH8)}.json"
            if (writeSheetCopy(uuid, bytes, path).isLeft()) kept = false
        }
        return kept
    }

    companion object {
        /** A relative path under `sheets/` with no traversal: the only paths a prefix read may open. */
        fun isSheetPath(rel: String): Boolean =
            rel.startsWith("${SidecarCodec.SHEETS_DIR}/") && !rel.contains("..") && !rel.contains('\\')
    }

    /** True when any opaque path's bytes on disk no longer hash to the sha the writer planned against. */
    fun opaqueChanged(slug: String, opaque: Map<String, String>): Boolean = opaque.any { (rel, sha) ->
        fs.readFileBytes("${dir(slug)}/$rel")?.let { ContentHasher.sha256(it) } != sha
    }

    /** Skips identical bytes so an unchanged file never dirties the git tree. */
    fun replace(path: String, bytes: ByteArray): DomainError? {
        val existing = fs.readFileBytes(path)
        if (existing != null && existing.contentEquals(bytes)) return null
        return writer.write(path, bytes, original = existing).leftOrNull()
    }

    /** Creates the parent directories, writes through temp+rename, then re-reads and compares the sha. */
    fun writeVerified(path: String, bytes: ByteArray): DomainError? {
        val dir = path.substringBeforeLast('/')
        fs.createDirectory(root())
        fs.createDirectory(dir.substringBeforeLast('/'))
        fs.createDirectory(dir)
        replace(path, bytes)?.let { return it }
        val back = fs.readFileBytes(path)
        if (back == null || ContentHasher.sha256(back) != ContentHasher.sha256(bytes)) {
            return DomainError.FileSystemError.WriteFailed(path, "read-back sha mismatch")
        }
        return null
    }

    /**
     * Adds `assets/stelekit-sketch/**/*.tmp` (a crash leftover is never committed) and the device-local `conflicts/`
     * rule to the graph's `.gitignore`. Only missing lines are appended; an existing line is never rewritten.
     */
    fun ensureIgnoreRule(): DomainError? {
        val path = "${graphRoot.trimEnd('/')}/.gitignore"
        val existing = fs.readFileBytes(path)
        val text = existing?.decodeToString().orEmpty()
        val present = text.lineSequence().map { it.trim() }.toSet()
        val missing = listOf(FileProjectSidecarStore.IGNORE_RULE, RetentionPolicy.CONFLICTS_IGNORE_RULE).filter { it !in present }
        if (missing.isEmpty()) return null
        val sep = if (text.isEmpty() || text.endsWith("\n")) "" else "\n"
        return writer.write(path, (text + sep + missing.joinToString("") { it + "\n" }).encodeToByteArray(), original = existing).leftOrNull()
    }
}

package dev.stapler.stelekit.error

import dev.stapler.stelekit.merge.WriteRefusedReason
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DomainErrorTest {

    @Test
    fun exhaustive_when_covers_all_variants() {
        val errors: List<DomainError> = listOf(
            DomainError.DatabaseError.WriteFailed("write"),
            DomainError.DatabaseError.ReadFailed("read"),
            DomainError.DatabaseError.NotFound("page", "abc"),
            DomainError.DatabaseError.TransactionFailed("tx"),
            DomainError.FileSystemError.NotFound("/path"),
            DomainError.FileSystemError.WriteFailed("/path", "write"),
            DomainError.FileSystemError.ReadFailed("/path", "read"),
            DomainError.FileSystemError.DeleteFailed("/path", "delete"),
            DomainError.ParseError.EmptyFile("/path"),
            DomainError.ParseError.InvalidSyntax("syntax"),
            DomainError.ParseError.MalformedMarkdown("md"),
            DomainError.ConflictError.DiskConflict("uuid", "conflict"),
            DomainError.ConflictError.ConcurrentWrite("uuid", "concurrent"),
            DomainError.ValidationError.InvalidUuid("bad-uuid"),
            DomainError.ValidationError.EmptyName("empty"),
            DomainError.ValidationError.ConstraintViolation("constraint"),
            DomainError.NetworkError.HttpError(404, "not found"),
            DomainError.NetworkError.CircuitOpen(),
            DomainError.NetworkError.Timeout("timeout"),
            DomainError.NetworkError.RequestFailed("request failed"),
            DomainError.GitError.CloneFailed("clone"),
            DomainError.GitError.FetchFailed("fetch"),
            DomainError.GitError.PushFailed("push"),
            DomainError.GitError.AuthFailed("auth"),
            DomainError.GitError.MergeConflict(1),
            DomainError.GitError.CommitFailed("commit"),
            DomainError.GitError.NotAGitRepo("/path"),
            DomainError.GitError.DetachedHead("/path"),
            DomainError.GitError.StaleLockFile("/path/.git/index.lock"),
            DomainError.GitError.SyncInProgress(null),
            DomainError.GitError.NotSupported("iOS"),
            DomainError.GitError.Offline,
            DomainError.GitError.EditingInProgress,
            DomainError.GitError.FirstSyncReviewPending,
            DomainError.GitError.RepairNeeded("MERGING"),
            DomainError.GitError.ConflictMarkersPresent(listOf("a.md")),
            DomainError.GitError.ScanIncomplete("too big"),
            DomainError.GitError.MassChangeBlocked(30, 20, listOf("a.md")),
            DomainError.GitError.AutoCommitDisabled(2),
            DomainError.GitError.CredentialExpired("expired"),
            DomainError.GitError.RateLimited(42),
            DomainError.GitError.FileTooLarge("assets/large.md.stek", 90_000_000, 75_000_000),
            DomainError.GitError.NetworkFailure("Failed to fetch"),
            DomainError.GitError.WorkingTreeSyncFailed("saf-to-shadow", "/path", "sync failed"),
            DomainError.GitError.WorkingTreeWriteBackFailed("/path", "write-back failed"),
            DomainError.GitError.WorkingTreeConcurrentEditDetected("/path"),
            DomainError.GitError.RetryExhausted(5, DomainError.GitError.FetchFailed("Fetch failed")),
            DomainError.GitError.ShallowHistoryInsufficient,
            DomainError.BleError.ConnectionFailed("ble connect"),
            DomainError.BleError.Gatt133(3, "gatt error"),
            DomainError.SensorError.PermissionDenied("camera"),
            DomainError.SensorError.HardwareUnavailable("lidar"),
            DomainError.SensorError.CaptureFailed("capture failed"),
            DomainError.ExportError.SerializationFailed("serialization failed"),
            DomainError.ExportError.ClipboardFailed("clipboard failed"),
            DomainError.ExportError.ShareFailed("share failed"),
            DomainError.ExportError.EncodingFailed("encoding failed"),
            DomainError.GitError.RemoteBranchNotFound("origin", "main", listOf("master")),
            DomainError.GitError.RemoteEmpty,
            DomainError.GitError.InvalidRefName("a..b"),
            DomainError.GitError.LfsRawBinaryRefused(listOf("assets/photo.png")),
            DomainError.GitError.LfsPointerCorrupt("assets/photo.png"),
            DomainError.GitError.LfsAuthFailed(readOnly = false),
            DomainError.GitError.LfsQuotaExceeded(null),
            DomainError.GitError.LfsObjectMissing("ab"),
            DomainError.GitError.LfsObjectIntegrityFailed("ab"),
            DomainError.GitError.LfsNotSupportedHere("web"),
            DomainError.GitError.LfsStorageInsufficient(10, 1),
            DomainError.QrTransferError.ChunkDecodeFailed,
            DomainError.QrTransferError.IntegrityCheckFailed,
            DomainError.QrTransferError.PayloadTooLarge(90000, 65536),
            DomainError.QrTransferError.MarkdownParseFailed,
            DomainError.QrTransferError.EnvelopeMalformed,
            DomainError.QrTransferError.OverwriteFailedPreviousContentAffected("page-uuid-123"),
            DomainError.MergeError.WriteRefused(WriteRefusedReason.InvalidPageName("x")),
            DomainError.MergeError.Retryable("channel closed"),
            DomainError.FileSystemError.AtomicWriteUnsupported("/path"),
            DomainError.FileSystemError.SymlinkRefused("/path"),
            DomainError.FileSystemError.StorageQuotaExceeded("/path"),
            DomainError.FileSystemError.WriterLeaseNotHeld("/path"),
            DomainError.FileSystemError.SheetIsV2("s1"),
            DomainError.StorageError.VerificationFailed("/path", "hash mismatch"),
            DomainError.StorageError.SourceInFlight("sync in progress"),
            DomainError.StorageError.DestinationNotWritable("/path"),
            DomainError.StorageError.PartialCopyDetected("/path"),
            DomainError.StorageError.InsufficientSpace(1000, 10),
            DomainError.StorageError.QuiesceTimedOut(30_000),
            DomainError.StorageError.ReopenFailed("g1"),
            DomainError.StorageError.RelocationFailed("/path"),
        )
        for (err in errors) {
            // exhaustive when — compile error if any branch is missing
            val msg: String = when (err) {
                is DomainError.DatabaseError.WriteFailed -> err.message
                is DomainError.DatabaseError.ReadFailed -> err.message
                is DomainError.DatabaseError.NotFound -> err.message
                is DomainError.DatabaseError.TransactionFailed -> err.message
                is DomainError.FileSystemError.NotFound -> err.message
                is DomainError.FileSystemError.WriteFailed -> err.message
                is DomainError.FileSystemError.ReadFailed -> err.message
                is DomainError.FileSystemError.DeleteFailed -> err.message
                is DomainError.FileSystemError.AtomicWriteUnsupported -> err.message
                is DomainError.FileSystemError.SymlinkRefused -> err.message
                is DomainError.FileSystemError.StorageQuotaExceeded -> err.message
                is DomainError.FileSystemError.WriterLeaseNotHeld -> err.message
                is DomainError.FileSystemError.SheetIsV2 -> err.message
                is DomainError.ParseError.EmptyFile -> err.message
                is DomainError.ParseError.InvalidSyntax -> err.message
                is DomainError.ParseError.MalformedMarkdown -> err.message
                is DomainError.ParseError.UnsupportedForm -> err.message
                is DomainError.ConflictError.DiskConflict -> err.message
                is DomainError.ConflictError.ConcurrentWrite -> err.message
                is DomainError.ValidationError.InvalidUuid -> err.message
                is DomainError.ValidationError.EmptyName -> err.message
                is DomainError.ValidationError.ConstraintViolation -> err.message
                is DomainError.NetworkError.HttpError -> err.message
                is DomainError.NetworkError.CircuitOpen -> err.message
                is DomainError.NetworkError.Timeout -> err.message
                is DomainError.NetworkError.RequestFailed -> err.message
                is DomainError.GitError.CloneFailed -> err.message
                is DomainError.GitError.FetchFailed -> err.message
                is DomainError.GitError.PushFailed -> err.message
                is DomainError.GitError.AuthFailed -> err.message
                is DomainError.GitError.MergeConflict -> err.message
                is DomainError.GitError.CommitFailed -> err.message
                is DomainError.GitError.NotAGitRepo -> err.message
                is DomainError.GitError.DetachedHead -> err.message
                is DomainError.GitError.StaleLockFile -> err.message
                is DomainError.GitError.SyncInProgress -> err.message
                is DomainError.GitError.NotSupported -> err.message
                DomainError.GitError.Offline -> err.message
                DomainError.GitError.EditingInProgress -> err.message
                DomainError.GitError.FirstSyncReviewPending -> err.message
                is DomainError.GitError.RepairNeeded -> err.message
                is DomainError.GitError.ConflictMarkersPresent -> err.message
                is DomainError.GitError.ScanIncomplete -> err.message
                is DomainError.GitError.MassChangeBlocked -> err.message
                is DomainError.GitError.AutoCommitDisabled -> err.message
                is DomainError.GitError.CredentialExpired -> err.message
                is DomainError.GitError.RateLimited -> err.message
                is DomainError.GitError.FileTooLarge -> err.message
                is DomainError.GitError.NetworkFailure -> err.message
                is DomainError.GitError.WorkingTreeSyncFailed -> err.message
                is DomainError.GitError.WorkingTreeWriteBackFailed -> err.message
                is DomainError.GitError.WorkingTreeConcurrentEditDetected -> err.message
                is DomainError.GitError.RetryExhausted -> err.message
                is DomainError.GitError.ShallowHistoryInsufficient -> err.message
                is DomainError.GitError.RemoteBranchNotFound -> err.message
                DomainError.GitError.RemoteEmpty -> err.message
                is DomainError.GitError.InvalidRefName -> err.message
                is DomainError.GitError.LfsRawBinaryRefused -> err.message
                is DomainError.GitError.LfsPointerCorrupt -> err.message
                is DomainError.GitError.LfsAuthFailed -> err.message
                is DomainError.GitError.LfsQuotaExceeded -> err.message
                is DomainError.GitError.LfsObjectMissing -> err.message
                is DomainError.GitError.LfsObjectIntegrityFailed -> err.message
                is DomainError.GitError.LfsNotSupportedHere -> err.message
                is DomainError.GitError.LfsStorageInsufficient -> err.message
                is DomainError.AttachmentError.CopyFailed -> err.message
                is DomainError.AttachmentError.PickerFailed -> err.message
                is DomainError.AttachmentError.AssetsDirectoryFailed -> err.message
                is DomainError.SensorError.PermissionDenied -> err.message
                is DomainError.SensorError.HardwareUnavailable -> err.message
                is DomainError.SensorError.CaptureFailed -> err.message
                is DomainError.BleError.ConnectionFailed -> err.message
                is DomainError.BleError.Gatt133 -> err.message
                is DomainError.ExportError.ClipboardFailed -> err.message
                is DomainError.ExportError.SerializationFailed -> err.message
                is DomainError.ExportError.ShareFailed -> err.message
                is DomainError.ExportError.EncodingFailed -> err.message
                DomainError.QrTransferError.ChunkDecodeFailed -> err.message
                DomainError.QrTransferError.IntegrityCheckFailed -> err.message
                is DomainError.QrTransferError.PayloadTooLarge -> err.message
                DomainError.QrTransferError.MarkdownParseFailed -> err.message
                DomainError.QrTransferError.EnvelopeMalformed -> err.message
                is DomainError.QrTransferError.OverwriteFailedPreviousContentAffected -> err.message
                is DomainError.MergeError.WriteRefused -> err.message
                is DomainError.MergeError.Retryable -> err.message
                is DomainError.StorageError.VerificationFailed -> err.message
                is DomainError.StorageError.SourceInFlight -> err.message
                is DomainError.StorageError.DestinationNotWritable -> err.message
                is DomainError.StorageError.PartialCopyDetected -> err.message
                is DomainError.StorageError.InsufficientSpace -> err.message
                is DomainError.StorageError.QuiesceTimedOut -> err.message
                is DomainError.StorageError.ReopenFailed -> err.message
                is DomainError.StorageError.RelocationFailed -> err.message
            }
            assertTrue(msg.isNotEmpty(), "Expected non-empty message for $err")
        }
    }

    @Test
    fun storageQuotaExceeded_should_HaveItsUiMessage() {
        val err = DomainError.FileSystemError.StorageQuotaExceeded("/g/a.json")
        assertEquals("Not enough browser storage to save", err.toUiMessage())
        assertTrue("/g/a.json" in err.message)
    }

    @Test
    fun writerLeaseNotHeld_should_HaveItsUiMessage() {
        val err = DomainError.FileSystemError.WriterLeaseNotHeld("/g/a.json")
        assertEquals("Another tab is editing these sketches", err.toUiMessage())
        assertTrue("/g/a.json" in err.message)
    }

    @Test
    fun lfsRawBinaryRefused_should_MapToTheOneLineRefusalText_When_OnePathIsHeld() {
        val err = DomainError.GitError.LfsRawBinaryRefused(listOf("assets/photo.png"))

        assertEquals("Refusing to commit assets/photo.png: it must be stored with Git LFS.", err.toSyncErrorMessage())
        assertEquals("Refusing to commit assets/photo.png: it must be stored with Git LFS.", err.toUiMessage())
    }

    @Test
    fun lfsRawBinaryRefused_should_SummariseTheTail_When_ManyPathsAreHeld() {
        val err = DomainError.GitError.LfsRawBinaryRefused((1..5).map { "a/$it.png" })

        assertEquals("Refusing to commit a/1.png, a/2.png, a/3.png and 2 more: it must be stored with Git LFS.", err.message)
    }

    @Test
    fun lfsQuotaExceeded_should_StartWithTheQuotaSentence_When_NoDetailIsKnown() {
        val message = DomainError.GitError.LfsQuotaExceeded(null).toSyncErrorMessage()

        assertTrue(message.startsWith("Your Git host's LFS quota is used up"), message)
    }

    @Test
    fun not_found_message_is_correct() {
        val err = DomainError.DatabaseError.NotFound("page", "abc")
        assertEquals("page not found: abc", err.message)
    }

    @Test
    fun throwable_extension_produces_write_failed() {
        val t = RuntimeException("disk full")
        val err = t.toDatabaseError()
        assertEquals("disk full", err.message)
    }

    @Test
    fun to_ui_message_covers_all_variants() {
        val errors: List<DomainError> = listOf(
            DomainError.DatabaseError.WriteFailed("w"),
            DomainError.DatabaseError.ReadFailed("r"),
            DomainError.DatabaseError.NotFound("p", "1"),
            DomainError.DatabaseError.TransactionFailed("tx"),
            DomainError.FileSystemError.NotFound("/f"),
            DomainError.FileSystemError.WriteFailed("/f", "w"),
            DomainError.FileSystemError.ReadFailed("/f", "r"),
            DomainError.FileSystemError.DeleteFailed("/f", "d"),
            DomainError.ParseError.EmptyFile("/f"),
            DomainError.ParseError.InvalidSyntax("s"),
            DomainError.ParseError.MalformedMarkdown("m"),
            DomainError.ConflictError.DiskConflict("u", "c"),
            DomainError.ConflictError.ConcurrentWrite("u", "c"),
            DomainError.ValidationError.InvalidUuid("bad"),
            DomainError.ValidationError.EmptyName("e"),
            DomainError.ValidationError.ConstraintViolation("v"),
            DomainError.NetworkError.HttpError(500, "err"),
            DomainError.NetworkError.CircuitOpen(),
            DomainError.NetworkError.Timeout("t"),
            DomainError.GitError.CloneFailed("clone"),
            DomainError.GitError.FetchFailed("fetch"),
            DomainError.GitError.PushFailed("push"),
            DomainError.GitError.AuthFailed("auth"),
            DomainError.GitError.MergeConflict(2),
            DomainError.GitError.CommitFailed("commit"),
            DomainError.GitError.NotAGitRepo("/path"),
            DomainError.GitError.DetachedHead("/path"),
            DomainError.GitError.StaleLockFile("/path/.git/index.lock"),
            DomainError.GitError.SyncInProgress(null),
            DomainError.GitError.NotSupported("iOS"),
            DomainError.GitError.Offline,
            DomainError.GitError.EditingInProgress,
            DomainError.GitError.CredentialExpired("expired"),
            DomainError.GitError.RateLimited(42),
            DomainError.GitError.FileTooLarge("assets/large.md.stek", 90_000_000, 75_000_000),
            DomainError.GitError.NetworkFailure("Failed to fetch"),
            DomainError.GitError.WorkingTreeSyncFailed("saf-to-shadow", "/path", "sync failed"),
            DomainError.GitError.WorkingTreeWriteBackFailed("/path", "write-back failed"),
            DomainError.GitError.WorkingTreeConcurrentEditDetected("/path"),
            DomainError.GitError.ShallowHistoryInsufficient,
            DomainError.NetworkError.RequestFailed("req failed"),
            DomainError.AttachmentError.CopyFailed("copy"),
            DomainError.AttachmentError.PickerFailed("picker"),
            DomainError.AttachmentError.AssetsDirectoryFailed("assets"),
            DomainError.SensorError.PermissionDenied("camera"),
            DomainError.SensorError.HardwareUnavailable("lidar"),
            DomainError.SensorError.CaptureFailed("capture"),
            DomainError.BleError.ConnectionFailed("ble connect"),
            DomainError.BleError.Gatt133(3, "gatt error"),
            DomainError.ExportError.ClipboardFailed("clipboard failed"),
            DomainError.ExportError.SerializationFailed("serialization failed"),
            DomainError.ExportError.ShareFailed("share failed"),
            DomainError.ExportError.EncodingFailed("encoding failed"),
            DomainError.QrTransferError.ChunkDecodeFailed,
            DomainError.QrTransferError.IntegrityCheckFailed,
            DomainError.QrTransferError.PayloadTooLarge(90000, 65536),
            DomainError.QrTransferError.MarkdownParseFailed,
            DomainError.QrTransferError.EnvelopeMalformed,
            DomainError.StorageError.VerificationFailed("/path", "hash mismatch"),
            DomainError.StorageError.SourceInFlight("sync in progress"),
            DomainError.StorageError.DestinationNotWritable("/path"),
            DomainError.StorageError.PartialCopyDetected("/path"),
            DomainError.StorageError.InsufficientSpace(1000, 10),
            DomainError.StorageError.QuiesceTimedOut(30_000),
            DomainError.StorageError.ReopenFailed("g1"),
            DomainError.StorageError.RelocationFailed("/path"),
        )
        for (err in errors) {
            assertTrue(err.toUiMessage().isNotEmpty(), "Expected non-empty UI message for $err")
        }
    }

    @Test
    fun syncInProgressAndStaleLockCopy_should_NeverReadAsAFailure() {
        val busy = DomainError.GitError.SyncInProgress(heldBy = null)
        val moving = DomainError.GitError.SyncInProgress(heldBy = dev.stapler.stelekit.error.SyncOrigin.Quiesce)
        val unsure = DomainError.GitError.StaleLockFile("/path/.git/index.lock")

        assertEquals("Already syncing", busy.toSyncErrorMessage())
        assertEquals("Already syncing", busy.toUiMessage())
        assertEquals("Moving your graph storage. Sync resumes afterwards.", moving.toSyncErrorMessage())
        assertEquals("Sync paused - retrying automatically", unsure.toSyncErrorMessage())
        assertEquals("Sync paused - retrying automatically", unsure.toUiMessage())
        assertEquals(null, unsure.verdict)
    }

    @Test
    fun toUiMessage_should_ReturnUserFacingSizeMessage_When_PayloadTooLarge() {
        val err = DomainError.QrTransferError.PayloadTooLarge(sizeBytes = 90000, maxBytes = 65536)

        val uiMessage = err.toUiMessage()

        assertEquals("This page is too large to send via QR", uiMessage)
        assertTrue(!uiMessage.contains("90000"), "UI message should not dump the raw byte count: $uiMessage")
        assertTrue(!uiMessage.contains("65536"), "UI message should not dump the raw byte count: $uiMessage")
    }

    @Test
    fun toUiMessage_should_ReturnSixDistinctMessages_When_CalledForEveryQrTransferErrorVariant() {
        // Six variants, not the original six: IncompleteTransfer and TransferCancelled were
        // removed as dead code (no principled call site — see ChunkBuffer.reassemble and
        // QrTransferCoordinator.cancel KDoc). EnvelopeMalformed was added afterward for the
        // page-name-envelope fix (see TransferPayloadEnvelope). OverwriteFailedPreviousContentAffected
        // was added for the Gate 2 C1 fix (QrImportService's overwrite-rollback no longer deletes
        // the pre-existing page — see QrImportService.import KDoc).
        val variants: List<DomainError.QrTransferError> = listOf(
            DomainError.QrTransferError.ChunkDecodeFailed,
            DomainError.QrTransferError.IntegrityCheckFailed,
            DomainError.QrTransferError.PayloadTooLarge(90000, 65536),
            DomainError.QrTransferError.MarkdownParseFailed,
            DomainError.QrTransferError.EnvelopeMalformed,
            DomainError.QrTransferError.OverwriteFailedPreviousContentAffected("page-uuid-123"),
        )

        val messages = variants.map { it.toUiMessage() }

        assertEquals(6, variants.size)
        assertEquals(messages.size, messages.toSet().size, "Expected all six QrTransferError variants to have distinct UI copy: $messages")
    }

    @Test
    fun rate_limited_message_never_suggests_manual_retry() {
        val err = DomainError.GitError.RateLimited(retryAfterSeconds = 42)

        val syncMessage = err.toSyncErrorMessage()

        assertTrue(
            syncMessage.contains("rate limit", ignoreCase = true),
            "Expected sync message to mention rate limiting: $syncMessage",
        )
        assertTrue(
            !syncMessage.contains("tap to retry", ignoreCase = true),
            "RateLimited is auto-resolving and must never suggest a manual retry: $syncMessage",
        )
    }

    @Test
    fun file_too_large_message_contains_path_and_both_byte_counts() {
        val err = DomainError.GitError.FileTooLarge(
            path = "assets/large-export.md.stek",
            sizeBytes = 90_000_000,
            maxBytes = 75_000_000,
        )

        assertTrue(err.message.contains("assets/large-export.md.stek"), "Expected message to contain the path: ${err.message}")
        assertTrue(err.message.contains("90000000") || err.message.contains("90_000_000"), "Expected message to contain the actual size: ${err.message}")
        assertTrue(err.message.contains("75000000") || err.message.contains("75_000_000"), "Expected message to contain the max size: ${err.message}")
    }

    @Test
    fun coverage_gate_canary() {
        assertEquals("small:4", coverageGateCanary(2))
        assertEquals("big:20", coverageGateCanary(10))
    }
}

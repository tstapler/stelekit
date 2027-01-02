// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.capture

import arrow.core.Either
import arrow.core.getOrElse
import dev.stapler.stelekit.db.GraphLoader
import dev.stapler.stelekit.db.GraphManager
import dev.stapler.stelekit.db.MoveInProgressFlag
import dev.stapler.stelekit.db.PageFileError
import dev.stapler.stelekit.db.PageFileResolver
import dev.stapler.stelekit.error.DomainError
import dev.stapler.stelekit.logging.Logger
import dev.stapler.stelekit.model.Block
import dev.stapler.stelekit.model.BlockPropertyKeys
import dev.stapler.stelekit.model.BlockUuid
import dev.stapler.stelekit.model.FilePath
import dev.stapler.stelekit.model.GraphId
import dev.stapler.stelekit.model.Page
import dev.stapler.stelekit.parsing.ParseMode
import dev.stapler.stelekit.repository.RepositorySet
import dev.stapler.stelekit.util.FractionalIndexing
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * Adds a capture from another program to a journal of the open graph, the way the editor would: through the editor's own
 * writer, and only while the database holds all that the journal's file holds. A page is saved by rendering it from the
 * database, so a line that only the file has (a phone wrote it, git pulled it) would be erased otherwise.
 *
 * It leaves reading such a file to the app's watcher, with its rules for conflicts; until then the capture waits. Only a
 * page that was made before its file was ever read is read here, because the watcher takes that file for an old one. The bullet carries the capture's id, so sending one again finds it, also after the file was read anew.
 */
class OpenGraphCaptureWriter(
    private val graphManager: GraphManager,
    private val hooks: ActiveWriteHooks,
    private val today: () -> LocalDate = { Clock.System.todayIn(TimeZone.currentSystemDefault()) },
) {
    private val logger = Logger("OpenGraphCaptureWriter")

    private class OpenGraph(val binding: ActiveWriteBinding, val loader: GraphLoader, val repos: RepositorySet)

    /** Waits a little for typing to be saved, without holding the graph's lock meanwhile. */
    suspend fun write(graphId: GraphId, text: String, captureId: String): CaptureDelivery {
        var patience = BUSY_PATIENCE
        while (true) {
            val result = writeOnce(graphId, text, captureId)
            if (result != PAGE_BUSY || patience <= Duration.ZERO) return result
            delay(BUSY_RETRY)
            patience -= BUSY_RETRY
        }
    }

    private suspend fun writeOnce(graphId: GraphId, text: String, captureId: String): CaptureDelivery =
        graphManager.graphWriteLock.withLockTimeout(graphId, LOCK_TIMEOUT, label = "capture from another program") {
            val open = openGraph(graphId)
            if (open == null) NOT_READY else open.add(text, captureId, mayReadFile = true)
        } ?: NOT_READY

    /** Null until the editor is composed for this graph and its loader works on the same folder and database. */
    private fun openGraph(graphId: GraphId): OpenGraph? {
        val binding = hooks.binding.value?.takeIf { it.graphId == graphId } ?: return null
        val loader = binding.graphLoader.takeIf { it.currentNotesPath == binding.graphPath } ?: return null
        val ready = graphManager.readyGraph.value?.takeIf { it.id == graphId && it.repoSet === binding.repoSet } ?: return null
        return OpenGraph(binding, loader, ready.repoSet).takeUnless { MoveInProgressFlag.isMoveInProgress(graphId.value) }
    }

    private suspend fun OpenGraph.add(text: String, captureId: String, mayReadFile: Boolean): CaptureDelivery {
        val date = OffGraphCapture.journalDateFor(captureId, today())
        val existing = repos.blockRepository.getBlockByUuid(BlockUuid(captureId)).first().getOrElse { return failed(it) }
        val page = existing?.let { repos.pageRepository.getPageByUuid(it.pageUuid).first().getOrElse { e -> return failed(e) } }
            ?: repos.journalService.getPageByJournalDate(date)
        val file = page?.filePath?.takeIf { it.isNotBlank() } ?: journalFile(date).getOrElse { return failed(it) }

        if (page != null && binding.isPageDirty(page.uuid)) return PAGE_BUSY
        if (!loader.isDatabaseCurrent(page, file)) {
            val neverRead = page != null && page.filePath.isNullOrBlank()
            if (!neverRead || !mayReadFile) return CaptureDelivery.Waiting(WaitReason.UNREAD_DISK_CHANGE)
            val content = binding.fileSystem.readFileSuspend(file) ?: return CaptureDelivery.Waiting(WaitReason.UNREAD_DISK_CHANGE)
            loader.applyExternalFileChange(FilePath(file), content, ParseMode.FULL)
            return add(text, captureId, mayReadFile = false)
        }
        if (existing != null && binding.fileSystem.readFileSuspend(file)?.contains("${BlockPropertyKeys.ID}:: $captureId") == true) {
            return CaptureDelivery.Written()
        }
        // A stop between the row and the file is repaired when the capture comes again, but it need not happen on a cancel.
        return withContext(NonCancellable) { save(page ?: repos.journalService.ensureJournal(date), existing, text, captureId) }
    }

    /** [existing] is the row of an earlier try whose file was not written. It may have been edited since, so it stays. */
    private suspend fun OpenGraph.save(page: Page, existing: Block?, text: String, captureId: String): CaptureDelivery {
        if (existing == null) {
            val lastPosition = blocksOf(page).getOrElse { return failed(it) }.maxOfOrNull { it.position }
            val now = Clock.System.now()
            val block = Block(
                uuid = BlockUuid(captureId),
                pageUuid = page.uuid,
                content = text,
                position = FractionalIndexing.generateKeyBetween(lastPosition, null),
                createdAt = now,
                updatedAt = now,
                properties = mapOf(BlockPropertyKeys.ID to captureId),
            )
            CaptureWriter.saveBlockWithFallback(repos, block)?.let { return failed("row not saved") }
        }
        // Read after the row is saved: edits that were queued for the database before it are in there now too.
        val blocks = blocksOf(page).getOrElse { return failed(it) }
        binding.graphWriter.savePage(page, blocks, binding.graphPath).onLeft { return failed(it) }
        // An edit whose save began before the row was there may still write its older list of blocks over this one.
        return if (binding.isPageDirty(page.uuid)) PAGE_BUSY else CaptureDelivery.Written()
    }

    private suspend fun OpenGraph.blocksOf(page: Page): Either<DomainError, List<Block>> =
        repos.blockRepository.getBlocksForPage(page.uuid).first()

    /** The day's file, in whichever of the two name styles it has. */
    private fun OpenGraph.journalFile(date: LocalDate): Either<PageFileError, String> {
        val stems = binding.fileSystem.listFiles(binding.graphPath.journalsDir()).map { it.substringBefore('.') }
        return PageFileResolver.resolveJournal(date, binding.graphPath, stems)
    }

    private fun failed(error: DomainError) = failed(error::class.simpleName)

    private fun failed(error: PageFileError) = failed(error::class.simpleName)

    /** [kind] of error only: a message can quote the page. */
    private fun failed(kind: String?): CaptureDelivery {
        logger.warn("Could not add a capture: $kind")
        return CaptureDelivery.Waiting(WaitReason.WRITE_FAILED)
    }

    private companion object {
        val PAGE_BUSY = CaptureDelivery.Waiting(WaitReason.PAGE_BUSY)
        val NOT_READY = CaptureDelivery.Waiting(WaitReason.NOT_READY)
        val LOCK_TIMEOUT = 2.seconds
        val BUSY_PATIENCE = 2.seconds
        val BUSY_RETRY = 100.milliseconds
    }
}

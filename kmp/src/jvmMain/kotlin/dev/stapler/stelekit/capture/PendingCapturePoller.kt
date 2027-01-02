// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.capture

import dev.stapler.stelekit.logging.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import kotlin.io.path.name

/**
 * Adds the [PendingCaptureFile]s that wait on disk to the notes: captures made while SteleKit was closed, or that had to
 * wait for something. Each file stays until its capture is in the journal's file, and goes through the same
 * [ExternalCaptureWriter] as the socket's captures.
 *
 * Runs on its own 5s poll loop (matching [dev.stapler.stelekit.db.GraphFileWatcher]'s
 * convention) plus once on [start] so cold-start replay isn't gated on the first tick.
 *
 * [onScanned] hears after each scan what keeps captures waiting; nothing when none is.
 */
class PendingCapturePoller(
    private val captures: ExternalCaptureWriter,
    private val directory: String = PendingCapturesDirectory.path(),
    private val pollIntervalMs: Long = 5_000L,
    private val onScanned: (Set<CaptureDelivery>) -> Unit = {},
) {

    private val logger = Logger("PendingCapturePoller")

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e ->
            logger.error("Poller failure", e)
        },
    )

    /** Why each waiting file was held back last time, so the log has a line per change and not one per scan. */
    private val held = mutableMapOf<String, CaptureDelivery>()

    /** Starts the poll loop: an immediate [scanOnce] followed by one every [pollIntervalMs]. */
    fun start() {
        scope.launch {
            while (isActive) {
                scanOnce()
                delay(pollIntervalMs)
            }
        }
    }

    /** Cancels the poll loop, e.g. on application shutdown. */
    fun stop() {
        scope.cancel()
    }

    /**
     * Replays every pending capture file in [directory], oldest first (filenames are UUIDv7
     * capture IDs, so lexical order is chronological). Each file's decode+write is isolated in
     * its own try/catch so one malformed or failing file never blocks the rest of the batch.
     */
    suspend fun scanOnce() {
        if (!captures.isReady) return

        val dir = Path.of(directory)
        if (!Files.isDirectory(dir)) return

        val files = Files.list(dir).use { stream ->
            stream.filter { it.name.endsWith(".json") }.sorted().toList()
        }
        held.keys.retainAll(files.map { it.name }.toSet())

        val reasons = mutableSetOf<CaptureDelivery>()
        for (file in files) {
            val delivery = replayOne(file) ?: continue
            if (delivery is CaptureDelivery.Written) continue
            if (held.put(file.name, delivery) != delivery) logger.info("Capture ${file.name} waits: $delivery")
            reasons += delivery
            // The others would only wait for the same thing again, each for a few seconds.
            if (delivery is CaptureDelivery.Waiting && delivery.reason in PASSES_FOR_ALL) break
        }
        onScanned(reasons)
    }

    /** Null when there is nothing to report: the file is gone, no capture at all, or another copy of the app is at it. */
    private suspend fun replayOne(file: Path): CaptureDelivery? = try {
        captures.exclusively {
            val pending = PendingCaptureFile.decode(Files.readString(file))
            captures.deliver(pending).also { if (it is CaptureDelivery.Written) Files.deleteIfExists(file) }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: NoSuchFileException) {
        null // Another running copy of the app was quicker.
    } catch (_: SerializationException) {
        logger.warn("Malformed pending capture file ${file.name}, renaming to .failed")
        renameToFailed(file)
        null
    } catch (e: Exception) {
        // Only the kind: a message can quote what was captured.
        logger.warn("Failed to replay pending capture ${file.name}, will retry next scan: ${e::class.simpleName}")
        CaptureDelivery.Waiting(WaitReason.WRITE_FAILED)
    }

    private fun renameToFailed(file: Path) {
        try {
            Files.move(file, file.resolveSibling("${file.name}.failed"))
        } catch (e: Exception) {
            logger.warn("Failed to rename malformed capture file ${file.name} to .failed", e)
        }
    }

    private companion object {
        val PASSES_FOR_ALL = setOf(WaitReason.NOT_READY, WaitReason.PAGE_BUSY)
    }
}

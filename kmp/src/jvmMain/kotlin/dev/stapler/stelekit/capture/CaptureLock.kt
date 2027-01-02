// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.capture

import dev.stapler.stelekit.logging.Logger
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.WRITE

/**
 * Lets one capture through at a time, in this app and across running copies of it. Each write reads a journal and saves
 * it whole, and two copies with different graphs open would otherwise both add the same waiting file.
 *
 * The system frees the lock when a program dies. Where a folder can't be locked (some network drives), only this app's
 * own writes are kept apart.
 */
internal class CaptureLock(private val folder: Path) {
    private val logger = Logger("CaptureLock")
    private val inThisApp = Mutex()
    private var reported = false

    /** Null, without running [block], while another copy of the app is at it. */
    suspend fun <T> withLock(block: suspend () -> T): T? = inThisApp.withLock {
        val channel = openLockFile() ?: return@withLock block()
        channel.use {
            val held = try {
                it.tryLock() ?: return@withLock null
            } catch (_: OverlappingFileLockException) {
                return@withLock null
            } catch (e: IOException) {
                reportOnce(e)
                null
            }
            try {
                block()
            } finally {
                held?.let(::release)
            }
        }
    }

    private fun openLockFile(): FileChannel? = try {
        Files.createDirectories(folder)
        FileChannel.open(folder.resolve("capture.lock"), CREATE, WRITE)
    } catch (e: IOException) {
        reportOnce(e)
        null
    }

    private fun release(lock: FileLock) {
        try {
            lock.release()
        } catch (e: IOException) {
            reportOnce(e) // Closing the file frees it too.
        }
    }

    private fun reportOnce(e: IOException) {
        if (reported) return
        reported = true
        logger.warn("No lock between running copies of SteleKit in $folder: ${e::class.simpleName}")
    }
}

// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.browser

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.APPEND
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.TRUNCATE_EXISTING
import java.nio.file.StandardOpenOption.WRITE
import kotlin.time.Clock

/** A short log of its own: the host ends after one save, and what it prints is seen by nobody. */
internal class BrowserHostLog(private val file: Path) {

    fun failure(message: String) {
        try {
            Files.createDirectories(file.parent)
            val full = Files.exists(file) && Files.size(file) > MAX_BYTES
            Files.writeString(file, "${Clock.System.now()} $message\n", CREATE, if (full) TRUNCATE_EXISTING else APPEND, WRITE)
        } catch (_: IOException) {
            System.err.println(message) // The browser still gets its answer.
        }
    }

    private companion object {
        const val MAX_BYTES = 256 * 1024
    }
}

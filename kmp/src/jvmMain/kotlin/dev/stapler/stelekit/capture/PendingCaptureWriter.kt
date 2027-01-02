// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.capture

import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermissions

/**
 * Writes a [PendingCaptureFile] atomically: the JSON body lands in a `.tmp` file first,
 * then an [Files.move] with [StandardCopyOption.ATOMIC_MOVE] publishes it under the final
 * `.json` name, so readers never observe a partially written capture file.
 */
object PendingCaptureWriter {

    fun write(pending: PendingCaptureFile, directory: String = PendingCapturesDirectory.path()): Path {
        val dir = Path.of(directory)
        Files.createDirectories(dir)
        keepPrivate(dir)

        val target = dir.resolve("${pending.captureId}.json")
        val tmp = dir.resolve("${pending.captureId}.json.tmp")
        try {
            FileChannel.open(tmp, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE).use {
                val body = ByteBuffer.wrap(pending.encode().toByteArray())
                while (body.hasRemaining()) it.write(body)
                it.force(true) // Or a power cut could leave an empty file under the final name.
            }
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(tmp)
        }
        return target
    }

    /** Captured pages and quotes are as private as the notes; the default umask would let other accounts read them. */
    private fun keepPrivate(dir: Path) {
        // Windows has no mode bits; the per-user home directory is the boundary there.
        if ("posix" !in dir.fileSystem.supportedFileAttributeViews()) return
        Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwx------"))
    }
}

// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0
// https://www.elastic.co/licensing/elastic-license

package dev.stapler.stelekit.capture

import java.io.IOException
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PendingCaptureWriterTest {

    private val folder = OpenGraphFixture.newFolder("pending-captures").resolve("made/when/needed")

    @Test
    fun a_capture_is_one_file_named_by_its_id() {
        val pending = capture("Call the dentist")

        val file = PendingCaptureWriter.write(pending, folder.toString())
        PendingCaptureWriter.write(pending, folder.toString())

        assertEquals(listOf("${pending.captureId}.json"), folder.listDirectoryEntries().map { it.name })
        assertEquals(pending, PendingCaptureFile.decode(file.readText()))
    }

    @Test
    fun a_write_that_fails_leaves_nothing_behind() {
        val pending = capture("Should not appear")
        Files.createDirectories(folder.resolve("${pending.captureId}.json/in-the-way"))

        assertFailsWith<IOException> { PendingCaptureWriter.write(pending, folder.toString()) }

        assertEquals(listOf("${pending.captureId}.json"), folder.listDirectoryEntries().map { it.name })
    }

    @Test
    fun only_its_owner_can_look_into_the_folder() {
        if ("posix" !in FileSystems.getDefault().supportedFileAttributeViews()) return
        PendingCaptureWriter.write(capture("private"), folder.toString())
        assertEquals(PosixFilePermissions.fromString("rwx------"), Files.getPosixFilePermissions(folder))
    }

    @Test
    fun a_development_copy_has_a_folder_and_socket_of_its_own() {
        val before = System.getProperty("stelekit.devDataDir")
        try {
            System.setProperty("stelekit.devDataDir", "/tmp/dev-copy")
            assertEquals("/tmp/dev-copy/pending-captures", PendingCapturesDirectory.path())
            assertEquals("/tmp/dev-copy/stelekit.sock", CaptureSocketPath.path())
        } finally {
            if (before == null) System.clearProperty("stelekit.devDataDir") else System.setProperty("stelekit.devDataDir", before)
        }
    }
}

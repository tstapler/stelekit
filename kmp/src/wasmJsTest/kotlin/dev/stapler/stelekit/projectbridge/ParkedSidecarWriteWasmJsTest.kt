// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.projectbridge

import dev.stapler.stelekit.db.sidecar.FakeFileSystem
import dev.stapler.stelekit.platform.AlwaysHeldSketchWriterLease
import dev.stapler.stelekit.platform.AtomicFileWriter
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlinx.coroutines.test.runTest

/**
 * Runs on wasm on purpose: replaying parked writes once iterated live map entries after clearing the
 * map, which the JVM tolerates and Kotlin/Wasm throws on, losing every parked write.
 */
class ParkedSidecarWriteWasmJsTest {

    @Test
    fun flushPending_should_WriteEveryParkedBundle_When_GitSyncEnds() = runTest {
        var busy = true
        val fs = FakeFileSystem()
        val store = FileProjectSidecarStore(
            fs, "/graph", AtomicFileWriter(fs, { it }, ".tmp") { 1_000_000_000L }, AlwaysHeldSketchWriterLease(), { busy },
        )
        val model = "{}".encodeToByteArray()
        for (slug in listOf("kitchen", "garage")) {
            assertEquals(SidecarWriteOutcome.Deferred, store.write(slug, mapOf(SidecarCodec.MODEL_PATH to model), emptyMap()))
        }
        busy = false

        assertEquals(2, store.flushPending())

        for (slug in listOf("kitchen", "garage")) {
            val path = "/graph/${FileProjectSidecarStore.ROOT_DIR}/$slug/${SidecarCodec.MODEL_PATH}"
            assertContentEquals(model, fs.readFileBytes(path), path)
        }
    }
}

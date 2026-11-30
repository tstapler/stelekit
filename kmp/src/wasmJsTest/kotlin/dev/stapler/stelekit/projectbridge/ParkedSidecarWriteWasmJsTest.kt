// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.projectbridge

import dev.stapler.stelekit.db.sidecar.FakeFileSystem
import dev.stapler.stelekit.platform.AtomicFileWriter
import dev.stapler.stelekit.platform.SketchWriterLease
import dev.stapler.stelekit.platform.SketchWriterLeaseState
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest

/**
 * Writes parked during a git sync must not be lost. Runs on wasm on purpose: replaying once read live
 * map entries after clearing the map, which the JVM tolerates and Kotlin/Wasm throws on.
 */
class ParkedSidecarWriteWasmJsTest {

    private class FailingFs : FakeFileSystem() {
        var throwOnRead: String? = null
        var refuseWrites = false

        override fun readFileBytes(path: String): ByteArray? {
            if (throwOnRead?.let { it in path } == true) error("read failed")
            return super.readFileBytes(path)
        }

        override fun writeFileBytes(path: String, data: ByteArray) = !refuseWrites && super.writeFileBytes(path, data)
    }

    private class Lease : SketchWriterLease {
        override val state = MutableStateFlow(SketchWriterLeaseState.Held)
        override var epoch = 0L
        override suspend fun acquire() = SketchWriterLeaseState.Held
        override fun release() = Unit
    }

    private val fs = FailingFs()
    private val lease = Lease()
    private var busy = true
    private val store = FileProjectSidecarStore(
        fs, "/graph", AtomicFileWriter(fs, { it }, ".tmp") { 1_000_000_000L }, lease, { busy },
    )
    private val older = "{}".encodeToByteArray()
    private val newer = """{"sheets":[]}""".encodeToByteArray()

    private fun dir(slug: String) = "/graph/${FileProjectSidecarStore.ROOT_DIR}/$slug"
    private fun modelOf(slug: String) = fs.readFileBytes("${dir(slug)}/${SidecarCodec.MODEL_PATH}")

    private suspend fun park(slug: String, files: Map<String, ByteArray> = mapOf(SidecarCodec.MODEL_PATH to older)) =
        assertEquals(SidecarWriteOutcome.Deferred, store.write(slug, files, emptyMap()))

    @Test
    fun flushPending_should_WriteEveryParkedBundle_When_GitSyncEnds() = runTest {
        park("kitchen")
        park("garage")
        busy = false

        assertEquals(2, store.flushPending())

        for (slug in listOf("kitchen", "garage")) assertContentEquals(older, modelOf(slug), slug)
        assertEquals(0, store.flushPending())
    }

    @Test
    fun flushPending_should_NotRevertANewerDirectWrite() = runTest {
        park("kitchen")
        busy = false
        assertEquals(SidecarWriteOutcome.Written, store.writeNow("kitchen", mapOf(SidecarCodec.MODEL_PATH to newer), emptyMap()))

        assertEquals(0, store.flushPending())

        assertContentEquals(newer, modelOf("kitchen"))
    }

    @Test
    fun flushPending_should_ReplayTheOthers_And_KeepTheOneThatThrows() = runTest {
        park("kitchen")
        park("garage")
        busy = false
        fs.throwOnRead = "/kitchen/"
        assertEquals(1, store.flushPending())
        assertContentEquals(older, modelOf("garage"))
        fs.throwOnRead = null

        assertEquals(1, store.flushPending())
        assertContentEquals(older, modelOf("kitchen"))
    }

    @Test
    fun flushPending_should_KeepABundle_When_ItsReplayFails() = runTest {
        park("kitchen")
        busy = false
        fs.refuseWrites = true
        assertEquals(0, store.flushPending())
        fs.refuseWrites = false

        assertEquals(1, store.flushPending())
    }

    @Test
    fun flushPending_should_DropABundle_When_TheSheetSetOnDiskChanged() = runTest {
        park("kitchen", mapOf(SidecarCodec.MODEL_PATH to newer))
        busy = false
        // As a git pull would: the model on disk now names a sheet the parked write knows nothing about.
        val pulled = """{"sheets":[{"uuid":"abc"}]}""".encodeToByteArray()
        fs.writeFileBytes("${dir("kitchen")}/${SidecarCodec.MODEL_PATH}", pulled)

        assertEquals(0, store.flushPending())

        assertEquals(1, store.staleOpaqueDropped)
        assertContentEquals(pulled, modelOf("kitchen"))
    }

    @Test
    fun aDirectWrite_should_SupersedeTheParkedOne_When_MadeThroughWrite() = runTest {
        park("kitchen")
        busy = false
        assertEquals(SidecarWriteOutcome.Written, store.write("kitchen", mapOf(SidecarCodec.MODEL_PATH to newer), emptyMap()))

        assertEquals(0, store.flushPending())
        assertContentEquals(newer, modelOf("kitchen"))
    }

    @Test
    fun aDirectWrite_should_NotDiscardAStaleEpochBundle() = runTest {
        park("kitchen")
        busy = false
        lease.epoch++
        assertEquals(SidecarWriteOutcome.Written, store.writeNow("kitchen", mapOf(SidecarCodec.MODEL_PATH to newer), emptyMap()))

        store.flushPending()

        assertEquals(1, store.staleBundlesKept)
        assertContentEquals(newer, modelOf("kitchen"))
    }

    @Test
    fun parking_should_RefuseTheNewWrite_When_TheHeldStaleBundleCannotBeSaved() = runTest {
        park("kitchen")
        lease.epoch++
        fs.refuseWrites = true
        assertIs<SidecarWriteOutcome.Failed>(store.write("kitchen", mapOf(SidecarCodec.MODEL_PATH to newer), emptyMap()))
        fs.refuseWrites = false

        park("kitchen", mapOf(SidecarCodec.MODEL_PATH to newer))
        assertEquals(1, store.staleBundlesKept, "the older bundle was saved before the new one replaced it")
    }

    @Test
    fun flushPending_should_KeepAStaleBundle_Until_ItsCopiesAreWritten() = runTest {
        val sheet = "{\"schema\":2}".encodeToByteArray()
        park("kitchen", mapOf(SidecarCodec.MODEL_PATH to older, "${SidecarCodec.SHEETS_DIR}/abc.v2.json" to sheet))
        busy = false
        lease.epoch++
        fs.refuseWrites = true
        assertEquals(0, store.flushPending())
        assertEquals(0, store.staleBundlesKept)
        fs.refuseWrites = false

        assertEquals(0, store.flushPending())

        assertEquals(1, store.staleBundlesKept)
        val copies = fs.listFiles("${dir("kitchen")}/${FileProjectSidecarStore.CONFLICTS_DIR}")
        assertTrue(copies.any { it.startsWith("abc.v2.conflict-") }, "sheet copy in $copies")
        assertTrue(fs.listFiles(dir("kitchen")).any { it.startsWith("project-model.conflict-") }, "model copy")
        assertEquals(null, modelOf("kitchen"), "a stale bundle never replaces the live model")
    }
}

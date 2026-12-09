@file:OptIn(dev.stapler.stelekit.repository.DirectRepositoryWrite::class)

package dev.stapler.stelekit.ui.library

import dev.stapler.stelekit.asset.AssetEntry
import dev.stapler.stelekit.asset.AssetMediaType
import dev.stapler.stelekit.asset.AssetUuid
import dev.stapler.stelekit.db.sidecar.FakeFileSystem
import dev.stapler.stelekit.repository.InMemoryAssetRepository
import dev.stapler.stelekit.ui.assets.assetIcon
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertNotNull
import kotlin.test.assertSame

class LibrarySessionTest {
    private fun entry(id: String) = AssetEntry(
        uuid = AssetUuid(id), filePath = "/g/assets/$id.png", relativePath = "../assets/$id.png", mediaType = AssetMediaType.IMAGE,
        subfolder = "files", tags = emptyList(), autoLabels = emptyList(), ocrText = null, cloudDescription = null,
        pageUuids = emptyList(), sizeBytes = 1, importedAtMs = 1, mlProcessed = false, mlAttemptedAt = null,
        mlFailed = false, contentHash = null, isOrphan = false, mlTagsSource = "NONE",
    )

    @Test
    fun theSessionKeepsOneViewModel_untilClosed() {
        val repos = dev.stapler.stelekit.repository.InMemoryLibraryRepository(
            InMemoryAssetRepository(),
            dev.stapler.stelekit.repository.InMemoryImageAnnotationRepository(),
            dev.stapler.stelekit.repository.InMemoryMeasurementAnnotationRepository(),
        )
        val session = LibrarySession(repos, null)
        val first = session.viewModel()
        assertSame(first, session.viewModel())
        session.close()
        assertNotNull(session.viewModel().also { it.close() })
        session.close()
    }

    @Test
    fun deleterRemovesTheAssetWithoutAWriteActor() = runBlocking {
        val assets = InMemoryAssetRepository()
        assets.saveAsset(entry("a1"))
        libraryAssetDeleter(assets, null)("a1")
        assertEquals(null, assets.getAssetByUuid(AssetUuid("a1")).first().getOrNull())
    }

    @Test
    fun deleterRemovesTheFileAsWellAsTheRow() = runBlocking {
        val assets = InMemoryAssetRepository()
        assets.saveAsset(entry("a1"))
        val fs = FakeFileSystem().also { it.writeFile("/g/assets/a1.png", "x") }

        val result = libraryAssetDeleter(assets, null, fs, "/g")("a1")

        assertTrue(result.isRight())
        assertFalse(fs.fileExists("/g/assets/a1.png"), "the dialog promises the file is removed")
        assertEquals(null, assets.getAssetByUuid(AssetUuid("a1")).first().getOrNull())
    }

    @Test
    fun deleterKeepsTheRowWhenTheFileCannotBeRemoved() = runBlocking {
        val assets = InMemoryAssetRepository()
        assets.saveAsset(entry("a1"))
        val stuck = object : FakeFileSystem() {
            override fun deleteFile(path: String) = false
        }.also { it.writeFile("/g/assets/a1.png", "x") }

        val result = libraryAssetDeleter(assets, null, stuck, "/g")("a1")

        assertTrue(result.isLeft())
        assertTrue(assets.getAssetByUuid(AssetUuid("a1")).first().getOrNull() != null, "a surviving file must keep its row or the next scan resurrects it")
    }

    @Test
    fun deleterLeavesAFileOutsideTheGraphAssetsFolderAlone() = runBlocking {
        val assets = InMemoryAssetRepository()
        assets.saveAsset(entry("a1").copy(relativePath = "../assets/a1.png", filePath = "/elsewhere/a1.png"))
        val fs = FakeFileSystem().also { it.writeFile("/elsewhere/a1.png", "x") }

        libraryAssetDeleter(assets, null, fs, "/g")("a1")

        assertTrue(fs.fileExists("/elsewhere/a1.png"), "a row whose file is outside the graph assets/ folder must never cost the user a file")
        assertEquals(null, assets.getAssetByUuid(AssetUuid("a1")).first().getOrNull())
    }

    @Test
    fun deleterToleratesAFileAlreadyGone() = runBlocking {
        val assets = InMemoryAssetRepository()
        assets.saveAsset(entry("a1"))

        assertTrue(libraryAssetDeleter(assets, null, FakeFileSystem(), "/g")("a1").isRight())
        assertEquals(null, assets.getAssetByUuid(AssetUuid("a1")).first().getOrNull())
    }

    @Test
    fun everyMediaTypeHasAnIcon() {
        AssetMediaType.entries.forEach { assertNotNull(assetIcon(it)) }
    }
}

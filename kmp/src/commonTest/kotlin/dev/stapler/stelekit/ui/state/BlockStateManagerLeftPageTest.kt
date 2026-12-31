// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.ui.state

import dev.stapler.stelekit.db.GraphLoader
import dev.stapler.stelekit.model.Block
import dev.stapler.stelekit.model.BlockUuid
import dev.stapler.stelekit.model.Page
import dev.stapler.stelekit.model.PageUuid
import dev.stapler.stelekit.repository.InMemoryBlockRepository
import dev.stapler.stelekit.repository.InMemoryPageRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Clock

/**
 * A page that was left stays in memory with nothing keeping it up to date, so an edit from elsewhere (an accepted
 * suggestion, an undo) must start from what the database holds, not from that copy.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BlockStateManagerLeftPageTest {
    private val now = Clock.System.now()
    private val pageUuid = PageUuid("left-page")
    private val repo = InMemoryBlockRepository()

    private fun block(index: Int, content: String, version: Long = 0) = Block(
        uuid = BlockUuid("left-$index"), pageUuid = pageUuid, content = content, position = "a$index",
        version = version, createdAt = now, updatedAt = now,
    )

    private suspend fun TestScope.manager(): BlockStateManager {
        val pages = InMemoryPageRepository()
        val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
        pages.savePage(Page(uuid = pageUuid, name = "P", createdAt = now, updatedAt = now))
        repo.saveBlocks(listOf(block(0, "met Ada"), block(1, "other")))
        val manager = BlockStateManager(repo, GraphLoader(FakeFileSystem(), pages, repo), scope)
        manager.observePage(pageUuid)
        manager.blocks.first { it[pageUuid.value]?.size == 2 }
        return manager
    }

    private fun TestScope.leave(manager: BlockStateManager) {
        manager.unobservePage(pageUuid)
        advanceTimeBy(6_000)
    }

    private fun BlockStateManager.texts() = blocksForPage(pageUuid.value).sortedBy { it.position }.map { it.content }

    @Test
    fun acceptedSuggestion_should_KeepWhatAnotherDeviceChanged() = runTest {
        val manager = manager()
        leave(manager)
        repo.saveBlock(block(1, "from the phone", version = 1))
        assertTrue(manager.replaceContentIfUnchanged(BlockUuid("left-0"), "met Ada", "met [[Ada]]"))
        assertEquals(listOf("met [[Ada]]", "from the phone"), manager.texts(), "this is what the file gets")
    }

    @Test
    fun acceptedSuggestion_should_BeComparedWithTheTextAsItIsNow() = runTest {
        val manager = manager()
        leave(manager)
        repo.saveBlock(block(0, "saw Ada", version = 1))
        assertFalse(manager.replaceContentIfUnchanged(BlockUuid("left-0"), "met Ada", "met [[Ada]]"))
        assertTrue(manager.replaceContentIfUnchanged(BlockUuid("left-0"), "saw Ada", "saw [[Ada]]"))
        assertEquals(listOf("saw [[Ada]]", "other"), manager.texts())
    }

    @Test
    fun undo_should_KeepWhatAnotherDeviceChanged() = runTest {
        val manager = manager()
        manager.updateBlockContent(BlockUuid("left-0"), "met Ada!", 1)
        leave(manager)
        repo.saveBlock(block(1, "from the phone", version = 1))
        manager.undo().join()
        assertEquals(listOf("met Ada", "from the phone"), manager.texts())
    }

    @Test
    fun editOfALeftPage_should_NotCountAsUnsaved_When_Written() = runTest {
        val manager = manager()
        leave(manager)
        manager.replaceContentIfUnchanged(BlockUuid("left-0"), "met Ada", "met [[Ada]]")
        assertEquals(emptySet(), manager.dirtyBlockUuids)
        assertEquals(emptySet(), manager.dirtyPageUuids.value)
    }
}

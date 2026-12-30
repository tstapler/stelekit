// Copyright (c) 2026 Tyler Stapler
// SPDX-License-Identifier: Elastic-2.0

package dev.stapler.stelekit.repository

import dev.stapler.stelekit.db.DriverFactory
import dev.stapler.stelekit.db.SteleDatabase
import dev.stapler.stelekit.model.Block
import dev.stapler.stelekit.model.BlockUuid
import dev.stapler.stelekit.model.Page
import dev.stapler.stelekit.model.PageUuid
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant

/** A block moved under itself or a descendant leaves the page tree, and so the markdown file. */
@OptIn(DirectRepositoryWrite::class)
class MoveBlockCycleTest {
    private val now = Instant.fromEpochSeconds(0)
    private val pageUuid = PageUuid("00000000-0000-0000-0000-000000000001")
    private fun uuid(i: Int) = BlockUuid("00000000-0000-0000-0001-00000000000$i")
    private fun block(i: Int, parent: Int?, level: Int) = Block(
        uuid = uuid(i), pageUuid = pageUuid, parentUuid = parent?.let(::uuid), content = "b$i",
        level = level, position = "a0", createdAt = now, updatedAt = now,
    )
    private val tree = listOf(block(1, null, 0), block(2, 1, 1), block(3, 2, 2))

    private fun assertRejectsCycles(repo: BlockRepository) = runBlocking {
        repo.saveBlocks(tree)
        suspend fun parents() = repo.getBlocksForPage(pageUuid).first().getOrNull().orEmpty()
            .associate { it.uuid to it.parentUuid }
        val before = parents()
        assertEquals(3, before.size)
        for (target in listOf(1, 2, 3)) {
            assertTrue(repo.moveBlock(uuid(1), uuid(target), "a5").isLeft(), "under b$target")
            assertEquals(before, parents(), "under b$target")
        }
    }

    @Test
    fun inMemory_should_RejectCycle() = assertRejectsCycles(InMemoryBlockRepository())

    @Test
    fun datalog_should_RejectCycle() = assertRejectsCycles(DatalogBlockRepository())

    @Test
    fun sqlDelight_should_RejectCycle() {
        val driver = DriverFactory().createDriver("jdbc:sqlite::memory:")
        val database = SteleDatabase(driver)
        runBlocking {
            SqlDelightPageRepository(database)
                .savePage(Page(uuid = pageUuid, name = "p", createdAt = now, updatedAt = now))
        }
        assertRejectsCycles(SqlDelightBlockRepository(database, driver))
    }
}

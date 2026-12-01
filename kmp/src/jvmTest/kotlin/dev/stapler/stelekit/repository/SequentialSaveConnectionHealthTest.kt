@file:OptIn(DirectRepositoryWrite::class)

package dev.stapler.stelekit.repository

import dev.stapler.stelekit.db.DriverFactory
import dev.stapler.stelekit.db.SteleDatabase
import dev.stapler.stelekit.model.Block
import dev.stapler.stelekit.model.BlockUuid
import dev.stapler.stelekit.model.Page
import dev.stapler.stelekit.model.PageUuid
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock

/**
 * A statement SQLite rejects can leave its pooled connection on a stale read snapshot, so a later save on it fails
 * with SQLITE_BUSY_SNAPSHOT or a read misses committed rows. That happened with malformed FTS5 control statements
 * run around every block save. One caller saving in sequence must never see either.
 */
class SequentialSaveConnectionHealthTest {

    @Test
    fun `sequential saves all succeed and are immediately readable`() = runBlocking<Unit> {
        val dir = createTempDirectory("stelekit_save_health_").toFile()
        val driver = DriverFactory().createDriver("jdbc:sqlite:${dir.resolve("graph.db").absolutePath}")
        try {
            val pages = SqlDelightPageRepository(SteleDatabase(driver))
            val blocks = SqlDelightBlockRepository(SteleDatabase(driver), driver)
            val now = Clock.System.now()
            val failures = mutableListOf<String>()
            repeat(SAVES) { i ->
                val page = PageUuid("page-$i")
                pages.savePage(Page(uuid = page, name = "P$i", createdAt = now, updatedAt = now))
                    .onLeft { failures += "#$i savePage: $it" }
                val block = Block(
                    uuid = BlockUuid("block-$i"), pageUuid = page, content = "text $i", position = "a0",
                    createdAt = now, updatedAt = now,
                )
                blocks.saveBlocks(listOf(block)).onLeft { failures += "#$i saveBlocks: $it" }
                val read = blocks.getBlocksForPage(page).first().getOrNull().orEmpty()
                if (read.size != 1) failures += "#$i read back ${read.size} blocks"
                // The other bulk write paths, so a bad statement around any of them shows up in the next save.
                val edited = block.copy(content = "edited $i", version = 1)
                blocks.saveBlocksDiff(emptyList(), listOf(edited)).onLeft { failures += "#$i saveBlocksDiff: $it" }
                val second = block.copy(uuid = BlockUuid("second-$i"), position = "a1")
                blocks.saveBlocksAtomicWithChainRepair(listOf(second), listOf(edited))
                    .onLeft { failures += "#$i chainRepair: $it" }
                when (i % 3) {
                    0 -> blocks.deleteBlocksForPage(page).onLeft { failures += "#$i delete: $it" }
                    1 -> blocks.deleteBlocksForPages(listOf(page)).onLeft { failures += "#$i deleteMany: $it" }
                }
            }
            assertEquals(emptyList(), failures.take(5), "${failures.size} failures in $SAVES saves")
        } finally {
            driver.close()
            dir.deleteRecursively()
        }
    }

    private companion object {
        const val SAVES = 300
    }
}

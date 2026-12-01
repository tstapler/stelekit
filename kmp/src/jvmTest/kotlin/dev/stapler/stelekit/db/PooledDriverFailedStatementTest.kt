@file:OptIn(dev.stapler.stelekit.repository.DirectRepositoryWrite::class)

package dev.stapler.stelekit.db

import app.cash.sqldelight.db.SqlDriver
import dev.stapler.stelekit.model.Block
import dev.stapler.stelekit.model.BlockUuid
import dev.stapler.stelekit.model.Page
import dev.stapler.stelekit.model.PageUuid
import dev.stapler.stelekit.repository.SqlDelightBlockRepository
import dev.stapler.stelekit.repository.SqlDelightPageRepository
import kotlinx.coroutines.runBlocking
import java.io.File
import java.sql.DriverManager
import java.util.Properties
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.time.Clock

/** A statement that fails must not change how the pool behaves for the statements after it. */
class PooledDriverFailedStatementTest {
    private val dir: File = createTempDirectory("stelekit_pool_failure_").toFile()
    private val url = "jdbc:sqlite:${dir.resolve("graph.db").absolutePath}"
    private val now = Clock.System.now()

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private fun page(id: String) = Page(uuid = PageUuid(id), name = id, createdAt = now, updatedAt = now)

    @Test
    fun `saves keep succeeding after a block for a missing page is rejected`() = runBlocking<Unit> {
        val driver = DriverFactory().createDriver(url)
        try {
            val pages = SqlDelightPageRepository(SteleDatabase(driver))
            val blocks = SqlDelightBlockRepository(SteleDatabase(driver), driver)
            val failures = mutableListOf<String>()
            repeat(ROUNDS) { i ->
                val orphan = Block(
                    uuid = BlockUuid("orphan-$i"), pageUuid = PageUuid("no-such-page"), content = "x", position = "a0",
                    createdAt = now, updatedAt = now,
                )
                // Fails the foreign key after the full-text index trigger has run.
                check(blocks.saveBlock(orphan).isLeft()) { "the orphan block must be rejected" }
                repeat(SAVES_PER_ROUND) { j ->
                    pages.savePage(page("p-$i-$j")).onLeft { failures += "round $i save $j: $it" }
                }
            }
            assertEquals(emptyList(), failures.take(5), "${failures.size} saves failed")
        } finally {
            driver.close()
        }
    }

    @Test
    fun `a failed BEGIN leaves the thread outside a transaction`() {
        val driver: SqlDriver = PooledJdbcSqliteDriver(
            url,
            Properties().apply {
                setProperty("journal_mode", "WAL")
                setProperty("transaction_mode", "IMMEDIATE")
                setProperty("busy_timeout", "50")
            },
            poolSize = 2,
        )
        try {
            driver.execute(null, "CREATE TABLE t(x)", 0)
            whileAnotherConnectionHoldsTheWriteLock { assertFailsWith<Exception> { driver.newTransaction() } }
            assertNull(driver.currentTransaction(), "the failed BEGIN must not leave a transaction open")
        } finally {
            driver.close()
        }
    }

    private fun whileAnotherConnectionHoldsTheWriteLock(block: () -> Unit) {
        DriverManager.getConnection(url).use { holder ->
            holder.createStatement().use { statement ->
                statement.execute("BEGIN IMMEDIATE")
                block()
                statement.execute("ROLLBACK")
            }
        }
    }

    private companion object {
        const val ROUNDS = 10
        const val SAVES_PER_ROUND = 8
    }
}

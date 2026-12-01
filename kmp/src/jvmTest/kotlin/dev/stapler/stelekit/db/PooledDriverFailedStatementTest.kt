@file:OptIn(dev.stapler.stelekit.repository.DirectRepositoryWrite::class)

package dev.stapler.stelekit.db

import app.cash.sqldelight.TransacterImpl
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import dev.stapler.stelekit.model.Block
import dev.stapler.stelekit.model.BlockUuid
import dev.stapler.stelekit.model.Page
import dev.stapler.stelekit.model.PageUuid
import dev.stapler.stelekit.repository.SqlDelightBlockRepository
import dev.stapler.stelekit.repository.SqlDelightPageRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.util.Properties
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotSame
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
    fun `a failed BEGIN leaves the thread and the pool usable`() = withSmallPool { driver ->
        whileAnotherConnectionHoldsTheWriteLock { assertFailsWith<Exception> { driver.newTransaction() } }
        assertNull(driver.currentTransaction(), "the failed BEGIN must not leave a transaction open")
        assertTransactionsWork(driver)
    }

    @Test
    fun `a failed COMMIT releases the write lock and the pool stays usable`() = withSmallPool { driver ->
        driver.execute(null, "CREATE TABLE parent(k INTEGER PRIMARY KEY)", 0)
        driver.execute(null, "CREATE TABLE child(k REFERENCES parent(k) DEFERRABLE INITIALLY DEFERRED)", 0)
        // The deferred foreign key is only checked by COMMIT.
        assertFailsWith<Exception> { transacter(driver).transaction { driver.execute(null, "INSERT INTO child VALUES (1)", 0) } }
        assertNull(driver.currentTransaction())
        assertTransactionsWork(driver)
    }

    @Test
    fun `a failed ROLLBACK does not leak its connection`() {
        withSmallPool { driver ->
            driver.execute(null, "CREATE TABLE u(k INTEGER PRIMARY KEY)", 0)
            // OR ROLLBACK ends the transaction inside SQLite, so the driver's own ROLLBACK then fails.
            assertFailsWith<Exception> {
                transacter(driver).transaction {
                    driver.execute(null, "INSERT INTO u VALUES (1)", 0)
                    driver.execute(null, "INSERT OR ROLLBACK INTO u VALUES (1)", 0)
                }
            }
            assertNull(driver.currentTransaction())
            assertTransactionsWork(driver)
        }
        assertNoOpenHandles()
    }

    @Test
    fun `a failed connection returned to a full pool is closed, not leaked`() {
        val driver = PooledJdbcSqliteDriver(url, properties(), poolSize = 1)
        driver.execute(null, "CREATE TABLE u(k INTEGER PRIMARY KEY)", 0)
        driver.execute(null, "INSERT INTO u VALUES (1)", 0)
        repeat(ROUNDS) {
            val pooled = driver.getConnection()
            val overflow = driver.getConnection()
            assertFailsWith<Exception> { pooled.prepareStatement("INSERT INTO u VALUES (1)").use { it.execute() } }
            driver.closeConnection(overflow) // takes the only slot
            driver.closeConnection(pooled)
        }
        driver.close()
        assertNoOpenHandles()
    }

    @Test
    fun `an in-memory database survives a failed COMMIT and ROLLBACK`() {
        val driver = PooledJdbcSqliteDriver("jdbc:sqlite::memory:", properties(), poolSize = 1)
        try {
            driver.execute(null, "CREATE TABLE t(x)", 0)
            driver.execute(null, "CREATE TABLE parent(k INTEGER PRIMARY KEY)", 0)
            driver.execute(null, "CREATE TABLE child(k REFERENCES parent(k) DEFERRABLE INITIALLY DEFERRED)", 0)
            driver.execute(null, "CREATE TABLE u(k INTEGER PRIMARY KEY)", 0)
            assertFailsWith<Exception> { transacter(driver).transaction { driver.execute(null, "INSERT INTO child VALUES (1)", 0) } }
            assertFailsWith<Exception> {
                transacter(driver).transaction {
                    driver.execute(null, "INSERT INTO u VALUES (1)", 0)
                    driver.execute(null, "INSERT OR ROLLBACK INTO u VALUES (1)", 0)
                }
            }
            transacter(driver).transaction { driver.execute(null, "INSERT INTO t VALUES (1)", 0) }
            assertEquals(0, count(driver, "child"), "the rejected row must not have been committed")
            assertEquals(1, count(driver, "t"))
        } finally {
            driver.close()
        }
    }

    @Test
    fun `every way of running a write marks the connection for replacement`() {
        val driver = PooledJdbcSqliteDriver(url, properties(), poolSize = 1)
        try {
            driver.execute(null, "CREATE TABLE u(k INTEGER PRIMARY KEY)", 0)
            driver.execute(null, "INSERT INTO u VALUES (1)", 0)
            val duplicate = "INSERT INTO u VALUES (1)"
            val writes: Map<String, (Connection) -> Unit> = mapOf(
                "execute" to { c -> c.prepareStatement(duplicate).use { it.execute() } },
                "executeUpdate" to { c -> c.prepareStatement(duplicate).use { it.executeUpdate() } },
                "executeLargeUpdate" to { c -> c.prepareStatement(duplicate).use { it.executeLargeUpdate() } },
                "executeBatch" to { c -> c.prepareStatement(duplicate).use { it.addBatch(); it.executeBatch() } },
                "statement execute" to { c -> c.createStatement().use { it.execute(duplicate) } },
                "statement executeUpdate" to { c -> c.createStatement().use { it.executeUpdate(duplicate) } },
                "statement executeBatch" to { c -> c.createStatement().use { it.addBatch(duplicate); it.executeBatch() } },
                "prepare" to { c -> c.prepareStatement("INSERT INTO missing VALUES (1)").close() },
            )
            for ((name, write) in writes) {
                val before = driver.getConnection()
                assertFailsWith<Exception>(name) { write(before) }
                driver.closeConnection(before)
                val after = driver.getConnection()
                assertNotSame(before, after, "$name: the connection should have been replaced")
                driver.closeConnection(after)
            }
        } finally {
            driver.close()
        }
    }

    @Test
    fun `the pool recovers when a replacement cannot be opened`() {
        val moved = File(dir.path + "-moved")
        val driver = PooledJdbcSqliteDriver(url, properties(), poolSize = 1)
        try {
            driver.execute(null, "CREATE TABLE t(x)", 0)
            val connection = driver.getConnection()
            check(dir.renameTo(moved))
            assertFailsWith<Exception> { connection.prepareStatement("INSERT INTO missing VALUES (1)").close() }
            driver.closeConnection(connection) // the replacement fails to open: no such directory
            check(moved.renameTo(dir))
            transacter(driver).transaction { driver.execute(null, "INSERT INTO t VALUES (1)", 0) }
            assertEquals(1, count(driver, "t"))
        } finally {
            driver.close()
            if (moved.exists()) moved.renameTo(dir)
        }
    }

    private fun count(driver: SqlDriver, table: String): Long =
        driver.executeQuery(null, "SELECT count(*) FROM $table", { cursor ->
            cursor.next()
            QueryResult.Value(cursor.getLong(0)!!)
        }, 0).value

    private fun assertNoOpenHandles() {
        val fds = File("/proc/self/fd")
        assumeTrue("needs /proc to count open files", fds.isDirectory)
        val database = dir.resolve("graph.db").canonicalPath
        val open = fds.listFiles().orEmpty().count { runCatching { it.canonicalPath }.getOrNull() == database }
        assertEquals(0, open, "connections still open after the driver was closed")
    }

    private fun properties() = Properties().apply {
        setProperty("journal_mode", "WAL")
        setProperty("transaction_mode", "IMMEDIATE")
        setProperty("foreign_keys", "true")
        setProperty("busy_timeout", "50")
    }

    private fun withSmallPool(block: (PooledJdbcSqliteDriver) -> Unit) {
        val driver = PooledJdbcSqliteDriver(url, properties(), poolSize = POOL)
        try {
            driver.execute(null, "CREATE TABLE t(x)", 0)
            block(driver)
        } finally {
            driver.close()
        }
    }

    private fun transacter(driver: SqlDriver) = object : TransacterImpl(driver) {}

    /** More transactions than the pool holds, so every pooled connection is used at least once. */
    private fun assertTransactionsWork(driver: SqlDriver) {
        repeat(POOL * 3) { transacter(driver).transaction { driver.execute(null, "INSERT INTO t VALUES (1)", 0) } }
        whileAnotherConnectionHoldsTheWriteLock {} // fails if a leaked transaction still holds the lock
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
        const val POOL = 3
        const val SAVES_PER_ROUND = 8
    }
}

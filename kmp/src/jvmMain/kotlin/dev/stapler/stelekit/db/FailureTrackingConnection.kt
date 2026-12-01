package dev.stapler.stelekit.db

import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.SQLException
import java.sql.Statement

/**
 * Remembers whether a write failed on this connection. SQLite can keep a read snapshot open after a statement fails
 * part-way (seen with FTS5), and every later use of the connection then reads old data or cannot write, so the pool
 * replaces it. Preparing and executing writes are tracked; a failure while running a query is not.
 */
internal class FailureTrackingConnection(val delegate: Connection) : Connection by delegate {
    @Volatile
    var failed = false
        private set

    private inline fun <T> tracking(block: () -> T): T = try {
        block()
    } catch (e: SQLException) {
        failed = true
        throw e
    }

    override fun prepareStatement(sql: String): PreparedStatement {
        val statement = tracking { delegate.prepareStatement(sql) }
        return object : PreparedStatement by statement {
            override fun execute(): Boolean = tracking { statement.execute() }
            override fun executeUpdate(): Int = tracking { statement.executeUpdate() }
            override fun executeLargeUpdate(): Long = tracking { statement.executeLargeUpdate() }
            override fun executeBatch(): IntArray = tracking { statement.executeBatch() }
        }
    }

    override fun createStatement(): Statement {
        val statement = delegate.createStatement()
        return object : Statement by statement {
            override fun execute(sql: String): Boolean = tracking { statement.execute(sql) }
            override fun executeUpdate(sql: String): Int = tracking { statement.executeUpdate(sql) }
            override fun executeBatch(): IntArray = tracking { statement.executeBatch() }
        }
    }
}

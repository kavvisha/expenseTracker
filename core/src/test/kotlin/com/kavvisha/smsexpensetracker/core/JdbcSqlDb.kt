package com.kavvisha.smsexpensetracker.core

import com.kavvisha.smsexpensetracker.core.db.Row
import com.kavvisha.smsexpensetracker.core.db.RunResult
import com.kavvisha.smsexpensetracker.core.db.SqlDb
import com.kavvisha.smsexpensetracker.core.db.migrate
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.Types

/** In-memory SQLite via sqlite-jdbc: the same queries the phone runs, tested for real. */
class JdbcSqlDb : SqlDb, AutoCloseable {
    private val conn: Connection = DriverManager.getConnection("jdbc:sqlite::memory:")

    init {
        exec("PRAGMA foreign_keys = ON")
        migrate(this)
    }

    private fun bind(ps: PreparedStatement, params: List<Any?>) {
        params.forEachIndexed { i, v ->
            val at = i + 1
            when (v) {
                null -> ps.setNull(at, Types.NULL)
                is String -> ps.setString(at, v)
                is Long -> ps.setLong(at, v)
                is Int -> ps.setLong(at, v.toLong())
                is Double -> ps.setDouble(at, v)
                is Float -> ps.setDouble(at, v.toDouble())
                is Boolean -> ps.setLong(at, if (v) 1 else 0)
                else -> error("Unsupported SQL parameter ${v::class}")
            }
        }
    }

    override fun exec(sql: String) {
        conn.createStatement().use { it.execute(sql) }
    }

    override fun run(sql: String, params: List<Any?>): RunResult {
        val changes = conn.prepareStatement(sql).use { ps ->
            bind(ps, params)
            ps.executeUpdate()
        }
        val rowId = conn.createStatement().use { s ->
            s.executeQuery("SELECT last_insert_rowid()").use { rs -> if (rs.next()) rs.getLong(1) else 0L }
        }
        return RunResult(changes, rowId)
    }

    override fun query(sql: String, params: List<Any?>): List<Row> = conn.prepareStatement(sql).use { ps ->
        bind(ps, params)
        ps.executeQuery().use { rs ->
            val md = rs.metaData
            val out = mutableListOf<Row>()
            while (rs.next()) {
                val values = LinkedHashMap<String, Any?>()
                for (i in 1..md.columnCount) {
                    values[md.getColumnLabel(i)] = when (val v = rs.getObject(i)) {
                        is Int -> v.toLong()
                        is Short -> v.toLong()
                        is Float -> v.toDouble()
                        else -> v
                    }
                }
                out.add(Row(values))
            }
            out
        }
    }

    override fun <T> transaction(block: () -> T): T {
        if (!conn.autoCommit) return block() // nested: join the outer transaction
        conn.autoCommit = false
        try {
            val result = block()
            conn.commit()
            return result
        } catch (e: Throwable) {
            conn.rollback()
            throw e
        } finally {
            conn.autoCommit = true
        }
    }

    override fun close() = conn.close()
}

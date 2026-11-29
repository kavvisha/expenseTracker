package com.kavvisha.smsexpensetracker.data

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteCursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteProgram
import com.kavvisha.smsexpensetracker.core.db.Row
import com.kavvisha.smsexpensetracker.core.db.RunResult
import com.kavvisha.smsexpensetracker.core.db.SqlDb
import com.kavvisha.smsexpensetracker.core.db.migrate

const val DATABASE_NAME = "expenses.db"

/**
 * SqlDb on the platform SQLite. Parameters are bound with their real types
 * (rawQuery would bind everything as text). WAL lets the UI read while an
 * import writes; the repository's write lock serialises writers.
 */
class AndroidSqlDb private constructor(private val db: SQLiteDatabase) : SqlDb {

    private fun bind(program: SQLiteProgram, params: List<Any?>) {
        params.forEachIndexed { i, v ->
            val at = i + 1
            when (v) {
                null -> program.bindNull(at)
                is String -> program.bindString(at, v)
                is Long -> program.bindLong(at, v)
                is Int -> program.bindLong(at, v.toLong())
                is Double -> program.bindDouble(at, v)
                is Float -> program.bindDouble(at, v.toDouble())
                is Boolean -> program.bindLong(at, if (v) 1 else 0)
                else -> error("Unsupported SQL parameter ${v::class}")
            }
        }
    }

    override fun exec(sql: String) = db.execSQL(sql)

    override fun run(sql: String, params: List<Any?>): RunResult =
        // A transaction pins one pooled connection, so last_insert_rowid() reads the right one.
        transaction {
            val changes = db.compileStatement(sql).use { st ->
                bind(st, params)
                st.executeUpdateDelete()
            }
            val rowId = db.compileStatement("SELECT last_insert_rowid()").use { it.simpleQueryForLong() }
            RunResult(changes, rowId)
        }

    override fun query(sql: String, params: List<Any?>): List<Row> {
        val factory = SQLiteDatabase.CursorFactory { _, driver, editTable, query ->
            bind(query, params)
            SQLiteCursor(driver, editTable, query)
        }
        return db.rawQueryWithFactory(factory, sql, null, "").use { c ->
            val names = c.columnNames
            val out = ArrayList<Row>(c.count.coerceAtLeast(0))
            while (c.moveToNext()) {
                val values = LinkedHashMap<String, Any?>(names.size)
                for (i in names.indices) {
                    values[names[i]] = when (c.getType(i)) {
                        Cursor.FIELD_TYPE_NULL -> null
                        Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                        Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
                        else -> c.getString(i)
                    }
                }
                out.add(Row(values))
            }
            out
        }
    }

    override fun <T> transaction(block: () -> T): T {
        db.beginTransactionNonExclusive()
        try {
            val result = block()
            db.setTransactionSuccessful()
            return result
        } finally {
            db.endTransaction()
        }
    }

    companion object {
        fun open(context: Context): AndroidSqlDb {
            val file = context.getDatabasePath(DATABASE_NAME)
            file.parentFile?.mkdirs()
            val native = SQLiteDatabase.openOrCreateDatabase(file, null)
            native.enableWriteAheadLogging()
            native.setForeignKeyConstraintsEnabled(true)
            return AndroidSqlDb(native).also { migrate(it) }
        }
    }
}

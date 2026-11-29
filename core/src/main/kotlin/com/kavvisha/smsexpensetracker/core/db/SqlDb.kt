package com.kavvisha.smsexpensetracker.core.db

/**
 * The small slice of SQLite the app needs. Implemented with
 * android.database.sqlite on the phone and with sqlite-jdbc in tests, so all
 * queries are tested for real. Calls are blocking: run them off the main thread.
 *
 * Parameter values may be String, Long, Int, Double, Boolean (stored as 1/0) or null.
 */
interface SqlDb {
    /** Executes ONE statement without results (Android's execSQL runs only the first). */
    fun exec(sql: String)

    fun run(sql: String, params: List<Any?> = emptyList()): RunResult

    fun query(sql: String, params: List<Any?> = emptyList()): List<Row>

    /** Runs block inside BEGIN/COMMIT, rolling back if it throws. */
    fun <T> transaction(block: () -> T): T
}

data class RunResult(val changes: Int, val lastInsertRowId: Long)

/** One result row. Values are Long, Double, String or null. */
class Row(private val values: Map<String, Any?>) {
    fun has(column: String) = values.containsKey(column)

    fun stringOrNull(column: String): String? = values[column]?.toString()

    fun string(column: String): String = stringOrNull(column) ?: error("$column is NULL")

    fun longOrNull(column: String): Long? = when (val v = values[column]) {
        null -> null
        is Number -> v.toLong()
        is String -> v.toLongOrNull()
        else -> null
    }

    fun long(column: String): Long = longOrNull(column) ?: 0L

    fun int(column: String): Int = long(column).toInt()

    fun doubleOrNull(column: String): Double? = when (val v = values[column]) {
        null -> null
        is Number -> v.toDouble()
        is String -> v.toDoubleOrNull()
        else -> null
    }

    fun double(column: String): Double = doubleOrNull(column) ?: 0.0

    override fun toString(): String = values.toString()

    override fun equals(other: Any?): Boolean = other is Row && other.values == values

    override fun hashCode(): Int = values.hashCode()
}

fun SqlDb.first(sql: String, params: List<Any?> = emptyList()): Row? = query(sql, params).firstOrNull()

/** Splits rows into multi-row INSERTs to cut per-statement overhead (≤ 900 parameters each). */
fun insertMany(db: SqlDb, head: String, columns: Int, rows: List<List<Any?>>): Int {
    if (rows.isEmpty()) return 0
    val rowsPerStatement = maxOf(1, 900 / columns)
    val placeholder = (1..columns).joinToString(",", "(", ")") { "?" }
    var changes = 0
    for (batch in rows.chunked(rowsPerStatement)) {
        val sql = "$head VALUES ${batch.joinToString(",") { placeholder }}"
        changes += db.run(sql, batch.flatten()).changes
    }
    return changes
}

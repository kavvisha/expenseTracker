package com.kavvisha.smsexpensetracker.core.db

import com.kavvisha.smsexpensetracker.core.DAY_MS
import com.kavvisha.smsexpensetracker.core.SmsRecord
import com.kavvisha.smsexpensetracker.core.rules.CompiledRules
import com.kavvisha.smsexpensetracker.core.rules.bankForSender
import com.kavvisha.smsexpensetracker.core.rules.normaliseSender
import com.kavvisha.smsexpensetracker.core.smsId
import com.kavvisha.smsexpensetracker.core.xml.SmsXmlParser
import java.io.FilterInputStream
import java.io.InputStream
import java.io.InputStreamReader

/** A file to import, opened as a byte stream (file:// or SAF content://). */
interface ByteSource {
    val name: String

    /** Total bytes, when known (for progress). */
    val size: Long?

    fun open(): InputStream
}

enum class ImportMode(val id: String) {
    /** 'file' and 'folder' skip messages older than watermark − 1 day. */
    FILE("file"),
    FOLDER("folder"),

    /** Reads everything; the unique key still prevents duplicates. */
    FULL("full"),
}

data class ImportProgress(
    val phase: Phase,
    val bytesRead: Long,
    val totalBytes: Long?,
    val scanned: Int,
    val bankSms: Int,
) {
    enum class Phase { READING, REBUILDING }
}

data class ImportResult(
    val fileName: String,
    val scanned: Int,
    val bankSms: Int,
    val newSms: Int,
    val skippedOld: Int,
    /** Highest message date seen in this file (bank senders only). */
    val newestMs: Long?,
    val watermarkMs: Long?,
    val warnings: List<String>,
    val rebuild: RebuildSummary,
)

/** A sender found in a backup file (received messages only). Kept in memory, never stored. */
data class SeenSender(
    val address: String,
    val messages: Int,
    val lastMs: Long,
    /** Text of the newest message, so the user can tell a bank from a shop or a person. */
    val lastBody: String,
)

/**
 * Lists who sent the received messages in a backup, most messages first.
 * Nothing is written to the database: senders the user does not pick are never stored.
 */
fun scanSenders(source: ByteSource, onProgress: ((bytesRead: Long) -> Unit)? = null): List<SeenSender> {
    class Acc(var address: String, var messages: Int = 0, var lastMs: Long = Long.MIN_VALUE, var lastBody: String = "")

    val byKey = HashMap<String, Acc>()
    var lastReported = -PROGRESS_STEP_BYTES
    val counting = CountingInputStream(source.open()) { total ->
        if (total - lastReported >= PROGRESS_STEP_BYTES) {
            lastReported = total
            onProgress?.invoke(total)
        }
    }
    InputStreamReader(counting, Charsets.UTF_8).use { reader ->
        SmsXmlParser(reader) { raw ->
            if (raw.type != "1" && raw.type != "") return@SmsXmlParser
            if (raw.address.isBlank()) return@SmsXmlParser
            val acc = byKey.getOrPut(normaliseSender(raw.address)) { Acc(raw.address) }
            acc.messages++
            if (raw.dateMs >= acc.lastMs) {
                acc.lastMs = raw.dateMs
                acc.lastBody = raw.body
                acc.address = raw.address
            }
        }.parse()
    }
    return byKey.values
        .map { SeenSender(it.address, it.messages, it.lastMs, it.lastBody) }
        .sortedWith(compareByDescending<SeenSender> { it.messages }.thenBy { it.address.lowercase() })
}

private const val SMS_INSERT ="INSERT OR IGNORE INTO sms (id, address, date_ms, body, import_id)"
private const val PROGRESS_STEP_BYTES = 64 * 1024L

/** Counts bytes as the reader pulls them, for the progress bar. */
private class CountingInputStream(input: InputStream, private val onBytes: (Long) -> Unit) : FilterInputStream(input) {
    private var total = 0L

    override fun read(): Int {
        val b = super.read()
        if (b >= 0) onBytes(++total)
        return b
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val n = super.read(b, off, len)
        if (n > 0) {
            total += n
            onBytes(total)
        }
        return n
    }
}

/**
 * Streams an SMS backup into the `sms` table (bank senders only, received
 * messages only), advances the watermark and rebuilds derived data.
 * Idempotent: the hash primary key makes re-imports and overlaps no-ops.
 */
fun importBackup(
    db: SqlDb,
    rules: CompiledRules,
    source: ByteSource,
    mode: ImportMode,
    onProgress: ((ImportProgress) -> Unit)? = null,
    now: () -> Long = System::currentTimeMillis,
): ImportResult = withWriteLock {
    val watermark = getWatermark(db)
    val cutoff = if (mode != ImportMode.FULL && watermark != null) watermark - DAY_MS else Long.MIN_VALUE

    val importId = db.run(
        "INSERT INTO import_log (started_at, source, file_name) VALUES (?, ?, ?)",
        listOf(now(), mode.id, source.name),
    ).lastInsertRowId

    var scanned = 0
    var bankSms = 0
    var skippedOld = 0
    var newSms = 0
    var newestMs: Long? = null
    var bytesRead = 0L
    var lastReported = -PROGRESS_STEP_BYTES
    val pending = ArrayList<SmsRecord>(400)

    fun report(phase: ImportProgress.Phase) =
        onProgress?.invoke(ImportProgress(phase, bytesRead, source.size, scanned, bankSms))

    fun flush() {
        if (pending.isEmpty()) return
        val rows = pending.map { listOf(it.id, it.address, it.dateMs, it.body, importId) }
        pending.clear()
        newSms += insertMany(db, SMS_INSERT, 5, rows)
    }

    var warnings: List<String> = emptyList()
    try {
        val counting = CountingInputStream(source.open()) { total ->
            bytesRead = total
            if (total - lastReported >= PROGRESS_STEP_BYTES) {
                lastReported = total
                report(ImportProgress.Phase.READING)
            }
        }
        InputStreamReader(counting, Charsets.UTF_8).use { reader ->
            val parser = SmsXmlParser(reader) { raw ->
                scanned++
                if (raw.type != "1" && raw.type != "") return@SmsXmlParser // received messages only
                if (bankForSender(rules, raw.address) == null) return@SmsXmlParser // personal SMS are never stored
                bankSms++
                if (newestMs == null || raw.dateMs > newestMs!!) newestMs = raw.dateMs
                if (raw.dateMs < cutoff) {
                    skippedOld++
                    return@SmsXmlParser
                }
                pending.add(SmsRecord(smsId(raw.address, raw.dateMs, raw.body), raw.address, raw.dateMs, raw.body))
                if (pending.size >= 400) flush()
            }
            parser.parse()
            warnings = parser.warnings.toList()
        }
        flush()
        report(ImportProgress.Phase.READING)
    } catch (e: Exception) {
        db.run(
            "UPDATE import_log SET finished_at = ?, scanned = ?, bank_sms = ?, new_sms = ?, error = ? WHERE id = ?",
            listOf(now(), scanned, bankSms, newSms, e.message ?: e.javaClass.simpleName, importId),
        )
        throw e
    }

    val newest = newestMs
    val watermarkMs = if (newest != null && (watermark == null || newest > watermark)) newest else watermark
    if (watermarkMs != null) setState(db, StateKeys.WATERMARK, watermarkMs.toString())

    report(ImportProgress.Phase.REBUILDING)
    val summary = rebuildAll(db, rules)

    db.run(
        "UPDATE import_log SET finished_at = ?, scanned = ?, bank_sms = ?, new_sms = ?, skipped_old = ? WHERE id = ?",
        listOf(now(), scanned, bankSms, newSms, skippedOld, importId),
    )

    ImportResult(
        fileName = source.name,
        scanned = scanned,
        bankSms = bankSms,
        newSms = newSms,
        skippedOld = skippedOld,
        newestMs = newestMs,
        watermarkMs = watermarkMs,
        warnings = warnings,
        rebuild = summary,
    )
}

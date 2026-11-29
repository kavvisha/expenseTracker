package com.kavvisha.smsexpensetracker.core.db

import com.kavvisha.smsexpensetracker.core.BalanceGapRecord
import com.kavvisha.smsexpensetracker.core.CategoryGroup
import com.kavvisha.smsexpensetracker.core.CategorySource
import com.kavvisha.smsexpensetracker.core.DateRange
import com.kavvisha.smsexpensetracker.core.Direction
import com.kavvisha.smsexpensetracker.core.FxMethod
import com.kavvisha.smsexpensetracker.core.MatchSpans
import com.kavvisha.smsexpensetracker.core.SmsRecord
import com.kavvisha.smsexpensetracker.core.Span
import com.kavvisha.smsexpensetracker.core.TxnRecord
import com.kavvisha.smsexpensetracker.core.TxnStatus
import com.kavvisha.smsexpensetracker.core.monthsBetween
import com.kavvisha.smsexpensetracker.core.rebuild
import com.kavvisha.smsexpensetracker.core.rules.BankDef
import com.kavvisha.smsexpensetracker.core.rules.CategoryDef
import com.kavvisha.smsexpensetracker.core.rules.builtinRulesJson
import com.kavvisha.smsexpensetracker.core.rules.withExtraCategories
import com.kavvisha.smsexpensetracker.core.sha256Hex
import com.kavvisha.smsexpensetracker.core.rules.CompiledRules
import com.kavvisha.smsexpensetracker.core.rules.SenderChoice
import com.kavvisha.smsexpensetracker.core.rules.builtinRules
import com.kavvisha.smsexpensetracker.core.rules.compileRules
import com.kavvisha.smsexpensetracker.core.rules.normaliseSender
import com.kavvisha.smsexpensetracker.core.rules.rulesFromOverride
import com.kavvisha.smsexpensetracker.core.rules.withSenderChoices
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

// ---------------------------------------------------------------------------
// Write lock: imports, rebuilds and edits never interleave. Re-entrant, so a
// locked function may call another one without deadlocking.
// ---------------------------------------------------------------------------

private val writeLock = ReentrantLock()

fun <T> withWriteLock(block: () -> T): T = writeLock.withLock(block)

// ---------------------------------------------------------------------------
// import_state
// ---------------------------------------------------------------------------

object StateKeys {
    const val WATERMARK = "watermark_ms"
    const val FOLDER_URI = "folder_uri"
    const val FOLDER_NAME = "folder_name"
    const val RULES_OVERRIDE = "rules_override"
    const val LAST_REFRESH_AT = "last_refresh_at"
    const val RULES_KEY = "rules_key"
}

fun getState(db: SqlDb, key: String): String? =
    db.first("SELECT value FROM import_state WHERE key = ?", listOf(key))?.stringOrNull("value")

fun setState(db: SqlDb, key: String, value: String?) {
    if (value == null) {
        db.run("DELETE FROM import_state WHERE key = ?", listOf(key))
    } else {
        db.run(
            "INSERT INTO import_state (key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value",
            listOf(key, value),
        )
    }
}

fun getWatermark(db: SqlDb): Long? = getState(db, StateKeys.WATERMARK)?.toLongOrNull()

class LoadedRules(
    val rules: CompiledRules,
    val overridden: Boolean,
    val error: String?,
    /** Hash of the rules text in use; a change means stored transactions should be re-derived. */
    val sourceKey: String = "",
)

/**
 * The active rules: a saved override if one is valid, else the bundled file;
 * with the user's sender choices and own categories applied.
 */
fun loadRules(db: SqlDb): LoadedRules {
    val choices = senderChoices(db)
    val extra = userCategories(db).map { it.toDef() }
    fun finish(r: CompiledRules) = r.withSenderChoices(choices).withExtraCategories(extra)
    val override = getState(db, StateKeys.RULES_OVERRIDE)
        ?: return LoadedRules(finish(builtinRules()), false, null, sha256Hex(builtinRulesJson))
    return try {
        LoadedRules(finish(rulesFromOverride(override)), true, null, sha256Hex(override))
    } catch (e: Exception) {
        LoadedRules(finish(builtinRules()), false, e.message, sha256Hex(builtinRulesJson))
    }
}

/**
 * After an app update changes the bundled rules (new categories or keywords),
 * re-derives stored transactions once so they pick the changes up. Returns
 * true when it rebuilt. Verified months stay verified: categories are not
 * part of the month fingerprint.
 */
fun rebuildIfRulesChanged(db: SqlDb, loaded: LoadedRules): Boolean = withWriteLock {
    if (getState(db, StateKeys.RULES_KEY) == loaded.sourceKey) return@withWriteLock false
    val hasData = (db.first("SELECT COUNT(*) AS n FROM sms")?.int("n") ?: 0) > 0
    if (hasData) rebuildAll(db, loaded.rules)
    setState(db, StateKeys.RULES_KEY, loaded.sourceKey)
    hasData
}

// ---------------------------------------------------------------------------
// The user's own categories
// ---------------------------------------------------------------------------

data class UserCategory(val id: String, val name: String, val group: CategoryGroup, val createdAt: Long) {
    fun toDef() = CategoryDef(id, name, group, emptyList())
}

fun userCategories(db: SqlDb): List<UserCategory> =
    db.query("SELECT id, name, grp, created_at FROM user_category ORDER BY created_at, id").map {
        UserCategory(
            it.string("id"),
            it.string("name"),
            CategoryGroup.of(it.stringOrNull("grp")) ?: CategoryGroup.EVERYDAY,
            it.long("created_at"),
        )
    }

/** Thrown for a name that is empty or already used; the message is shown to the user. */
class CategoryNameError(message: String) : Exception(message)

private fun checkCategoryName(rules: CompiledRules, name: String, exceptId: String?): String {
    val clean = name.trim().replace(Regex("\\s+"), " ")
    if (clean.isEmpty()) throw CategoryNameError("Enter a name for the category.")
    if (clean.length > 60) throw CategoryNameError("Use a shorter name (60 characters at most).")
    val clash = rules.categoryById.values.firstOrNull { it.id != exceptId && it.name.equals(clean, ignoreCase = true) }
    if (clash != null) throw CategoryNameError("There is already a category called “${clash.name}”.")
    return clean
}

/** Adds a category and returns its id. Call loadRules afterwards. */
fun addUserCategory(
    db: SqlDb,
    rules: CompiledRules,
    name: String,
    group: CategoryGroup,
    now: Long = System.currentTimeMillis(),
): String = withWriteLock {
    val clean = checkCategoryName(rules, name, null)
    val base = "u_" + java.lang.Long.toString(now, 36)
    var id = base
    var i = 1
    while (id in rules.categoryById || db.first("SELECT id FROM user_category WHERE id = ?", listOf(id)) != null) {
        id = base + "_" + i++
    }
    db.run("INSERT INTO user_category (id, name, grp, created_at) VALUES (?, ?, ?, ?)", listOf(id, clean, group.id, now))
    id
}

/** Renames a category or moves it to another group. Totals pick the group up straight away. */
fun updateUserCategory(db: SqlDb, rules: CompiledRules, id: String, name: String, group: CategoryGroup) {
    withWriteLock {
        val clean = checkCategoryName(rules, name, id)
        db.run("UPDATE user_category SET name = ?, grp = ? WHERE id = ?", listOf(clean, group.id, id))
    }
}

/** Deletes a category; its vendors go back to automatic categories. Call loadRules, then rebuildAll. */
fun deleteUserCategory(db: SqlDb, id: String) {
    withWriteLock {
        db.transaction {
            db.run("DELETE FROM merchant_category WHERE category = ?", listOf(id))
            db.run("DELETE FROM user_category WHERE id = ?", listOf(id))
        }
    }
}

/** How many vendors the user assigned to each category. */
fun vendorsPerCategory(db: SqlDb): Map<String, Int> =
    db.query("SELECT category, COUNT(*) AS n FROM merchant_category GROUP BY category")
        .associate { it.string("category") to it.int("n") }

// ---------------------------------------------------------------------------
// SMS senders: which ones are read as bank alerts
// ---------------------------------------------------------------------------

fun senderChoices(db: SqlDb): List<SenderChoice> =
    db.query("SELECT display, bank, enabled FROM sender_choice ORDER BY display").map {
        SenderChoice(it.string("display"), it.stringOrNull("bank"), it.long("enabled") != 0L)
    }

/** Turns a sender on or off, or adds one for a bank. Call loadRules and rebuildAll afterwards. */
fun saveSenderChoice(db: SqlDb, address: String, bankId: String?, enabled: Boolean) {
    withWriteLock {
        db.run(
            """
            INSERT INTO sender_choice (address, display, bank, enabled) VALUES (?, ?, ?, ?)
            ON CONFLICT(address) DO UPDATE SET display = excluded.display, bank = excluded.bank, enabled = excluded.enabled
            """.trimIndent(),
            listOf(normaliseSender(address), address.trim(), bankId, if (enabled) 1L else 0L),
        )
    }
}

/** Forgets a choice: a built-in sender goes back to on, an added one is no longer read. */
fun deleteSenderChoice(db: SqlDb, address: String) {
    withWriteLock { db.run("DELETE FROM sender_choice WHERE address = ?", listOf(normaliseSender(address))) }
}

data class SenderInfo(
    /** Normalised address (lower-case, no spaces). */
    val key: String,
    /** As the SMS app shows it. */
    val address: String,
    val bank: BankDef?,
    /** Listed in rules.json (vs added by the user). */
    val builtin: Boolean,
    val enabled: Boolean,
    /** Messages stored from this sender (including ones hidden while it is off). */
    val stored: Int,
)

/** Every sender the rules know or the user added, with on/off state and stored-message counts. */
fun senderOverview(db: SqlDb, rules: CompiledRules): List<SenderInfo> {
    val stored = HashMap<String, Int>()
    for (r in db.query("SELECT address, COUNT(*) AS n FROM sms GROUP BY address")) {
        val key = normaliseSender(r.string("address"))
        stored[key] = (stored[key] ?: 0) + r.int("n")
    }
    val choices = senderChoices(db).associateBy { normaliseSender(it.address) }
    val out = LinkedHashMap<String, SenderInfo>()
    for (bank in rules.source.banks) {
        for (sender in bank.senders) {
            val key = normaliseSender(sender)
            if (key in out) continue
            val choice = choices[key]
            out[key] = SenderInfo(key, sender, bank, builtin = true, enabled = choice?.enabled ?: true, stored = stored[key] ?: 0)
        }
    }
    for ((key, choice) in choices) {
        if (key in out) continue
        out[key] = SenderInfo(
            key, choice.address, choice.bankId?.let { rules.banks[it] }, builtin = false, enabled = choice.enabled, stored = stored[key] ?: 0,
        )
    }
    return out.values.toList()
}

/** Validates then stores an override (null restores the bundled rules). Throws RulesError when invalid. */
fun saveRulesOverride(db: SqlDb, json: String?): CompiledRules {
    val rules = if (json != null) compileRules(json) else builtinRules()
    setState(db, StateKeys.RULES_OVERRIDE, json)
    return rules
}

// ---------------------------------------------------------------------------
// Rebuild: derive txn / balance_gap / month_state from the sms table
// ---------------------------------------------------------------------------

data class RebuildSummary(
    val txnCount: Int,
    val gapCount: Int,
    /** Months whose verified flag was cleared because their transactions changed. */
    val unverifiedMonths: List<String>,
)

private val TXN_COLUMNS = listOf(
    "id", "sms_id", "rule_id", "bank", "account_key", "account", "date_ms", "month", "merchant", "merchant_key",
    "currency", "amount_orig", "amount_lkr", "fx_method", "fx_rate", "balance_after", "direction", "status",
    "reason", "category", "category_source", "match_spans", "linked_sms_id",
)

internal fun spansToJson(spans: MatchSpans?): String? {
    if (spans.isNullOrEmpty()) return null
    return JsonObject(spans.mapValues { (_, s) -> JsonArray(listOf(JsonPrimitive(s.start), JsonPrimitive(s.end))) }).toString()
}

internal fun spansFromJson(json: String?): MatchSpans? {
    if (json.isNullOrEmpty()) return null
    return try {
        Json.parseToJsonElement(json).jsonObject.mapValues { (_, v) ->
            val a = v.jsonArray
            Span(a[0].jsonPrimitive.int, a[1].jsonPrimitive.int)
        }
    } catch (_: Exception) {
        null
    }
}

private fun txnRow(t: TxnRecord): List<Any?> = listOf(
    t.id, t.smsId, t.ruleId, t.bank, t.accountKey, t.account, t.dateMs, t.month, t.merchant, t.merchantKey,
    t.currency, t.amountOrig, t.amountLkr, t.fxMethod?.id, t.fxRate, t.balanceAfter, t.direction?.id, t.status.id,
    t.reason, t.category, t.categorySource?.id, spansToJson(t.matchSpans), t.linkedSmsId,
)

private val GAP_COLUMNS = listOf(
    "account", "month", "from_txn", "to_txn", "gap_lkr", "account_key", "from_date_ms", "to_date_ms", "expected_lkr", "actual_lkr",
)

private fun gapRow(g: BalanceGapRecord): List<Any?> = listOf(
    g.account, g.month, g.fromTxn, g.toTxn, g.gapLkr, g.accountKey, g.fromDateMs, g.toDateMs, g.expectedBalance, g.actualBalance,
)

fun loadUserMap(db: SqlDb): Map<String, String> =
    db.query("SELECT merchant, category FROM merchant_category").associate { it.string("merchant") to it.string("category") }

/** Re-derives every transaction from the stored SMS. Takes the write lock. */
fun rebuildAll(db: SqlDb, rules: CompiledRules): RebuildSummary = withWriteLock {
    val sms = db.query("SELECT id, address, date_ms, body FROM sms").map {
        SmsRecord(it.string("id"), it.string("address"), it.long("date_ms"), it.string("body"))
    }
    val out = rebuild(sms, rules, loadUserMap(db))

    val previous = db.query("SELECT month, verified_at, fingerprint FROM month_state").associateBy { it.string("month") }
    val unverifiedMonths = mutableListOf<String>()

    db.transaction {
        db.run("DELETE FROM balance_gap")
        db.run("DELETE FROM txn")
        insertMany(db, "INSERT INTO txn (${TXN_COLUMNS.joinToString(",")})", TXN_COLUMNS.size, out.txns.map(::txnRow))
        insertMany(db, "INSERT INTO balance_gap (${GAP_COLUMNS.joinToString(",")})", GAP_COLUMNS.size, out.gaps.map(::gapRow))
        for ((month, fingerprint) in out.monthFingerprints) {
            val prev = previous[month]
            val prevFingerprint = prev?.stringOrNull("fingerprint")
            val changed = prevFingerprint != null && prevFingerprint != fingerprint
            val clear = changed && prev?.longOrNull("verified_at") != null
            if (clear) unverifiedMonths.add(month)
            db.run(
                """
                INSERT INTO month_state (month, verified_at, fingerprint) VALUES (?, NULL, ?)
                ON CONFLICT(month) DO UPDATE SET fingerprint = excluded.fingerprint,
                  verified_at = CASE WHEN ? THEN NULL ELSE month_state.verified_at END
                """.trimIndent(),
                listOf(month, fingerprint, if (clear) 1L else 0L),
            )
        }
    }
    RebuildSummary(out.txns.size, out.gaps.size, unverifiedMonths.sorted())
}

// ---------------------------------------------------------------------------
// Month list
// ---------------------------------------------------------------------------

data class MonthSummary(
    val month: String,
    /** sum(counted) + sum(refund), all categories. */
    val total: Double = 0.0,
    val everyday: Double = 0.0,
    val cash: Double = 0.0,
    val loans: Double = 0.0,
    val transfers: Double = 0.0,
    /** Counted + refund rows. */
    val txnCount: Int = 0,
    val counted: Int = 0,
    val refunds: Int = 0,
    val excluded: Int = 0,
    val unrecognised: Int = 0,
    val estimated: Int = 0,
    val gaps: Int = 0,
    val verifiedAt: Long? = null,
    /** Vendors whose category was guessed (no keyword, no correction): see monthVendors. */
    val vendorsToCategorise: Int = 0,
    /** Counted + refund rows in "not counted as spending" categories (e.g. credit card payments): left out of every total. */
    val notCounted: Double = 0.0,
    val notCountedCount: Int = 0,
)

private fun cents(n: Double): Double = Math.round(n * 100) / 100.0

fun groupOf(rules: CompiledRules, category: String?): CategoryGroup =
    rules.categoryById[category ?: ""]?.group ?: CategoryGroup.EVERYDAY

fun monthSummaries(db: SqlDb, rules: CompiledRules): List<MonthSummary> {
    val rows = db.query(
        """
        SELECT month, status, category, COUNT(*) AS n, COALESCE(SUM(amount_lkr), 0) AS total,
               SUM(CASE WHEN fx_method = 'estimated' AND status IN ('counted', 'refund') THEN 1 ELSE 0 END) AS estimated
          FROM txn GROUP BY month, status, category
        """.trimIndent(),
    )
    val gaps = db.query("SELECT month, COUNT(*) AS n FROM balance_gap GROUP BY month")
    val states = db.query("SELECT month, verified_at FROM month_state")

    val byMonth = LinkedHashMap<String, MonthSummary>()
    fun update(month: String, f: (MonthSummary) -> MonthSummary) {
        byMonth[month] = f(byMonth[month] ?: MonthSummary(month))
    }
    for (r in rows) {
        val n = r.int("n")
        val total = r.double("total")
        when (TxnStatus.of(r.stringOrNull("status"))) {
            TxnStatus.EXCLUDED -> update(r.string("month")) { it.copy(excluded = it.excluded + n) }
            TxnStatus.UNRECOGNISED -> update(r.string("month")) { it.copy(unrecognised = it.unrecognised + n) }
            else -> update(r.string("month")) {
                if (!groupOf(rules, r.stringOrNull("category")).counts) {
                    return@update it.copy(notCounted = it.notCounted + total, notCountedCount = it.notCountedCount + n)
                }
                val counted = TxnStatus.of(r.stringOrNull("status")) == TxnStatus.COUNTED
                var s = it.copy(
                    counted = it.counted + if (counted) n else 0,
                    refunds = it.refunds + if (counted) 0 else n,
                    txnCount = it.txnCount + n,
                    total = it.total + total,
                    estimated = it.estimated + r.int("estimated"),
                )
                s = when (groupOf(rules, r.stringOrNull("category"))) {
                    CategoryGroup.EVERYDAY -> s.copy(everyday = s.everyday + total)
                    CategoryGroup.CASH -> s.copy(cash = s.cash + total)
                    CategoryGroup.LOAN -> s.copy(loans = s.loans + total)
                    CategoryGroup.TRANSFER -> s.copy(transfers = s.transfers + total)
                    CategoryGroup.NOT_SPENDING -> s
                }
                s
            }
        }
    }
    val guessed = db.query(
        """
        SELECT month, COUNT(DISTINCT merchant_key) AS n FROM txn
         WHERE status IN ('counted', 'refund') AND merchant_key IS NOT NULL AND category_source IN ($GUESSED_SOURCES_SQL)
         GROUP BY month
        """.trimIndent(),
    )
    for (g in guessed) {
        val month = g.string("month")
        if (month in byMonth) update(month) { it.copy(vendorsToCategorise = g.int("n")) }
    }
    for (g in gaps) {
        val month = g.stringOrNull("month") ?: continue
        if (month in byMonth) update(month) { it.copy(gaps = g.int("n")) }
    }
    for (st in states) {
        val month = st.string("month")
        if (month in byMonth) update(month) { it.copy(verifiedAt = st.longOrNull("verified_at")) }
    }
    return byMonth.values
        .map {
            it.copy(
                total = cents(it.total), everyday = cents(it.everyday), cash = cents(it.cash),
                loans = cents(it.loans), transfers = cents(it.transfers), notCounted = cents(it.notCounted),
            )
        }
        .sortedByDescending { it.month }
}

// ---------------------------------------------------------------------------
// Month detail
// ---------------------------------------------------------------------------

/** A transaction with its original SMS. */
data class TxnRow(val txn: TxnRecord, val address: String, val body: String)

private fun fromDb(r: Row): TxnRow = TxnRow(
    txn = TxnRecord(
        id = r.long("id"),
        smsId = r.string("sms_id"),
        ruleId = r.stringOrNull("rule_id"),
        bank = r.stringOrNull("bank"),
        accountKey = r.stringOrNull("account_key"),
        account = r.stringOrNull("account"),
        dateMs = r.long("date_ms"),
        month = r.string("month"),
        merchant = r.stringOrNull("merchant"),
        merchantKey = r.stringOrNull("merchant_key"),
        currency = r.stringOrNull("currency"),
        amountOrig = r.doubleOrNull("amount_orig"),
        amountLkr = r.doubleOrNull("amount_lkr"),
        fxMethod = FxMethod.of(r.stringOrNull("fx_method")),
        fxRate = r.doubleOrNull("fx_rate"),
        balanceAfter = r.doubleOrNull("balance_after"),
        direction = Direction.of(r.stringOrNull("direction")),
        status = TxnStatus.of(r.stringOrNull("status")) ?: TxnStatus.UNRECOGNISED,
        reason = r.stringOrNull("reason"),
        category = r.stringOrNull("category"),
        categorySource = CategorySource.of(r.stringOrNull("category_source")),
        matchSpans = spansFromJson(r.stringOrNull("match_spans")),
        linkedSmsId = r.stringOrNull("linked_sms_id"),
    ),
    address = r.string("address"),
    body = r.string("body"),
)

private const val TXN_SELECT = "SELECT t.*, s.address AS address, s.body AS body FROM txn t JOIN sms s ON s.id = t.sms_id"

fun monthTransactions(db: SqlDb, month: String): List<TxnRow> =
    db.query("$TXN_SELECT WHERE t.month = ? ORDER BY t.date_ms DESC, t.id DESC", listOf(month)).map(::fromDb)

fun transactionBySms(db: SqlDb, smsId: String): TxnRow? =
    db.first("$TXN_SELECT WHERE t.sms_id = ?", listOf(smsId))?.let(::fromDb)

fun monthGaps(db: SqlDb, month: String): List<BalanceGapRecord> =
    db.query("SELECT * FROM balance_gap WHERE month = ? ORDER BY to_date_ms", listOf(month)).map {
        BalanceGapRecord(
            accountKey = it.stringOrNull("account_key") ?: "",
            account = it.stringOrNull("account") ?: "",
            month = it.string("month"),
            fromTxn = it.long("from_txn"),
            toTxn = it.long("to_txn"),
            fromDateMs = it.long("from_date_ms"),
            toDateMs = it.long("to_date_ms"),
            expectedBalance = it.double("expected_lkr"),
            actualBalance = it.double("actual_lkr"),
            gapLkr = it.double("gap_lkr"),
        )
    }

fun monthVerifiedAt(db: SqlDb, month: String): Long? =
    db.first("SELECT verified_at FROM month_state WHERE month = ?", listOf(month))?.longOrNull("verified_at")

fun setMonthVerified(db: SqlDb, month: String, verified: Boolean, now: Long = System.currentTimeMillis()) {
    withWriteLock {
        db.run(
            """
            INSERT INTO month_state (month, verified_at) VALUES (?, ?)
            ON CONFLICT(month) DO UPDATE SET verified_at = excluded.verified_at
            """.trimIndent(),
            listOf(month, if (verified) now else null),
        )
    }
}

// ---------------------------------------------------------------------------
// Vendors of a month (merchant → category assignment)
// ---------------------------------------------------------------------------

/**
 * Category sources that mean "the SMS gave no clue": the rule's default or
 * the foreign-currency fallback. These vendors are worth a manual category.
 */
val GUESSED_SOURCES = setOf(CategorySource.FALLBACK, CategorySource.FOREIGN)
private val GUESSED_SOURCES_SQL = GUESSED_SOURCES.joinToString(",") { "'${it.id}'" }

/** One vendor (merchant key) in a month, with its counted + refund totals. */
data class VendorSummary(
    val merchantKey: String,
    /** Display name as the SMS wrote it. */
    val merchant: String,
    /** The category most of this month's transactions have. */
    val category: String?,
    val source: CategorySource?,
    /** Some of this month's transactions have a guessed category. */
    val needsCategory: Boolean,
    val txnCount: Int,
    val total: Double,
    /** Counted + refund transactions from this vendor in every month (what a new category applies to). */
    val allMonthsCount: Int,
)

/** Every vendor with counted or refunded spending in the month; guessed ones first, then by amount. */
fun monthVendors(db: SqlDb, month: String): List<VendorSummary> = vendorSummaries(db, month)

/** Every vendor across all months; counts and totals cover all months. */
fun allVendors(db: SqlDb): List<VendorSummary> = vendorSummaries(db, null)

/** Vendors still on a guessed category, across all months. */
fun guessedVendorCount(db: SqlDb): Int = db.first(
    """
    SELECT COUNT(DISTINCT merchant_key) AS n FROM txn
     WHERE status IN ('counted', 'refund') AND merchant_key IS NOT NULL AND category_source IN ($GUESSED_SOURCES_SQL)
    """.trimIndent(),
)?.int("n") ?: 0

/** Vendors of one month, or of all months when month is null. */
fun vendorSummaries(db: SqlDb, month: String?): List<VendorSummary> {
    val monthClause = if (month != null) "AND month = ?" else ""
    val groups = db.query(
        """
        SELECT merchant_key, MIN(merchant) AS merchant, category, category_source,
               COUNT(*) AS n, COALESCE(SUM(amount_lkr), 0) AS total
          FROM txn
         WHERE status IN ('counted', 'refund') AND merchant_key IS NOT NULL $monthClause
         GROUP BY merchant_key, category, category_source
        """.trimIndent(),
        listOfNotNull(month),
    )
    val allMonths = if (month == null) emptyMap() else db.query(
        """
        SELECT merchant_key, COUNT(*) AS n FROM txn
         WHERE status IN ('counted', 'refund')
           AND merchant_key IN (SELECT merchant_key FROM txn WHERE month = ? AND merchant_key IS NOT NULL)
         GROUP BY merchant_key
        """.trimIndent(),
        listOf(month),
    ).associate { it.string("merchant_key") to it.int("n") }

    return groups.groupBy { it.string("merchant_key") }.map { (key, rows) ->
        val sources = rows.map { CategorySource.of(it.stringOrNull("category_source")) }
        val dominant = rows.maxWith(
            compareBy<Row> { it.int("n") }.thenBy { CategorySource.of(it.stringOrNull("category_source")) == CategorySource.USER },
        )
        VendorSummary(
            merchantKey = key,
            merchant = rows.mapNotNull { it.stringOrNull("merchant") }.minOrNull() ?: key,
            category = dominant.stringOrNull("category"),
            source = if (CategorySource.USER in sources) CategorySource.USER else CategorySource.of(dominant.stringOrNull("category_source")),
            needsCategory = sources.any { it in GUESSED_SOURCES },
            txnCount = rows.sumOf { it.int("n") },
            total = cents(rows.sumOf { it.double("total") }),
            allMonthsCount = allMonths[key] ?: rows.sumOf { it.int("n") },
        )
    }.sortedWith(
        compareByDescending<VendorSummary> { it.needsCategory }.thenByDescending { kotlin.math.abs(it.total) }.thenBy { it.merchant },
    )
}

/**
 * The SMS behind a vendor's spending, newest first: one month, or every month
 * when month is null. Lets the user check what the shop is before categorising it.
 */
fun vendorTransactions(db: SqlDb, merchantKey: String, month: String? = null, limit: Int = 100): List<TxnRow> {
    val where = if (month != null) "AND t.month = ?" else ""
    val params: List<Any?> = listOfNotNull(merchantKey, month) + limit.toLong()
    return db.query(
        "$TXN_SELECT WHERE t.merchant_key = ? AND t.status IN ('counted', 'refund') $where ORDER BY t.date_ms DESC LIMIT ?",
        params,
    ).map(::fromDb)
}

// ---------------------------------------------------------------------------
// Spending by category over a period
// ---------------------------------------------------------------------------

/** Spending in one category (null = uncategorised) over a period: counted + refunds. */
data class CategoryTotal(
    val category: String?,
    val total: Double,
    val count: Int,
    /** False for "not counted as spending" categories: listed, but outside the totals. */
    val counted: Boolean = true,
)

data class MonthTotal(val month: String, val total: Double, val count: Int)

data class PeriodSummary(
    val range: DateRange,
    /** sum(counted) + sum(refund) in the period, all categories. */
    val total: Double,
    val everyday: Double,
    val cash: Double,
    val loans: Double,
    val transfers: Double,
    /** Counted + refund transactions. */
    val txnCount: Int,
    /** Largest first. */
    val byCategory: List<CategoryTotal>,
    /** Every month the period touches, oldest first; months without spending are 0. */
    val byMonth: List<MonthTotal>,
    /** Vendors in the period whose category was only guessed. */
    val guessedVendors: Int,
    /** First and last stored bank SMS overall, to explain periods that reach beyond the data. */
    val dataFromMs: Long?,
    val dataToMs: Long?,
    /** Spending in "not counted" categories (e.g. credit card payments), left out of the totals above. */
    val notCounted: Double = 0.0,
)

private const val SPENDING = "status IN ('counted', 'refund')"

fun periodSummary(db: SqlDb, rules: CompiledRules, range: DateRange): PeriodSummary {
    val rows = db.query(
        """
        SELECT month, category, COUNT(*) AS n, COALESCE(SUM(amount_lkr), 0) AS total
          FROM txn WHERE $SPENDING AND date_ms BETWEEN ? AND ?
         GROUP BY month, category
        """.trimIndent(),
        listOf(range.fromMs, range.toMs),
    )
    val byCategory = LinkedHashMap<String?, Pair<Double, Int>>()
    val byMonth = LinkedHashMap<String, Pair<Double, Int>>()
    var everyday = 0.0
    var cash = 0.0
    var loans = 0.0
    var transfers = 0.0
    var notCounted = 0.0
    for (r in rows) {
        val category = r.stringOrNull("category")
        val n = r.int("n")
        val amount = r.double("total")
        byCategory[category] = (byCategory[category] ?: (0.0 to 0)).let { (t, c) -> (t + amount) to (c + n) }
        val group = groupOf(rules, category)
        if (!group.counts) {
            notCounted += amount
            continue
        }
        val month = r.string("month")
        byMonth[month] = (byMonth[month] ?: (0.0 to 0)).let { (t, c) -> (t + amount) to (c + n) }
        when (group) {
            CategoryGroup.EVERYDAY -> everyday += amount
            CategoryGroup.CASH -> cash += amount
            CategoryGroup.LOAN -> loans += amount
            CategoryGroup.TRANSFER -> transfers += amount
            CategoryGroup.NOT_SPENDING -> Unit
        }
    }
    val guessed = db.first(
        """
        SELECT COUNT(DISTINCT merchant_key) AS n FROM txn
         WHERE $SPENDING AND date_ms BETWEEN ? AND ? AND merchant_key IS NOT NULL AND category_source IN ($GUESSED_SOURCES_SQL)
        """.trimIndent(),
        listOf(range.fromMs, range.toMs),
    )?.int("n") ?: 0
    val data = db.first("SELECT MIN(date_ms) AS a, MAX(date_ms) AS b FROM sms")

    return PeriodSummary(
        range = range,
        total = cents(everyday + cash + loans + transfers),
        everyday = cents(everyday),
        cash = cents(cash),
        loans = cents(loans),
        transfers = cents(transfers),
        txnCount = byCategory.filterKeys { groupOf(rules, it).counts }.values.sumOf { it.second },
        // Counted categories by amount, then the not-counted ones at the end.
        byCategory = byCategory.map { (id, v) -> CategoryTotal(id, cents(v.first), v.second, groupOf(rules, id).counts) }
            .sortedWith(compareByDescending<CategoryTotal> { it.counted }.thenByDescending { it.total }.thenBy { it.category ?: "" }),
        byMonth = monthsBetween(range.fromMonth, range.toMonth).map { m ->
            val v = byMonth[m]
            MonthTotal(m, cents(v?.first ?: 0.0), v?.second ?: 0)
        },
        guessedVendors = guessed,
        dataFromMs = data?.longOrNull("a"),
        dataToMs = data?.longOrNull("b"),
        notCounted = cents(notCounted),
    )
}

/** Counted and refunded transactions of one category (null = uncategorised) in the period, newest first. */
fun periodTransactions(db: SqlDb, range: DateRange, category: String?, limit: Int = 500): List<TxnRow> {
    val categoryClause = if (category == null) "t.category IS NULL" else "t.category = ?"
    val params: List<Any?> = listOf(range.fromMs, range.toMs) + listOfNotNull(category) + limit.toLong()
    return db.query(
        "$TXN_SELECT WHERE t.$SPENDING AND t.date_ms BETWEEN ? AND ? AND $categoryClause ORDER BY t.date_ms DESC, t.id DESC LIMIT ?",
        params,
    ).map(::fromDb)
}

// ---------------------------------------------------------------------------
// User corrections
// ---------------------------------------------------------------------------

fun merchantTxnCount(db: SqlDb, merchantKey: String): Int =
    db.first("SELECT COUNT(*) AS n FROM txn WHERE merchant_key = ?", listOf(merchantKey))?.int("n") ?: 0

/**
 * Saves merchant → category and applies it to every transaction from that
 * merchant (and refunds that inherited their category from one of them).
 */
fun setMerchantCategory(db: SqlDb, merchantKey: String, category: String): Int = withWriteLock {
    db.transaction {
        db.run(
            "INSERT INTO merchant_category (merchant, category) VALUES (?, ?) ON CONFLICT(merchant) DO UPDATE SET category = excluded.category",
            listOf(merchantKey, category),
        )
        var changed = db.run(
            "UPDATE txn SET category = ?, category_source = 'user' WHERE merchant_key = ? AND status IN ('counted', 'refund')",
            listOf(category, merchantKey),
        ).changes
        changed += db.run(
            """
            UPDATE txn SET category = ? WHERE status = 'refund' AND category_source = 'original'
              AND linked_sms_id IN (SELECT sms_id FROM txn WHERE merchant_key = ?)
            """.trimIndent(),
            listOf(category, merchantKey),
        ).changes
        changed
    }
}

/** Removes a mapping and recomputes categories from the rules. */
fun clearMerchantCategory(db: SqlDb, merchantKey: String, rules: CompiledRules) {
    withWriteLock {
        db.run("DELETE FROM merchant_category WHERE merchant = ?", listOf(merchantKey))
        rebuildAll(db, rules)
    }
}

data class MerchantMapping(val merchant: String, val category: String, val txns: Int)

fun merchantMappings(db: SqlDb): List<MerchantMapping> = db.query(
    """
    SELECT m.merchant, m.category, (SELECT COUNT(*) FROM txn t WHERE t.merchant_key = m.merchant) AS txns
      FROM merchant_category m ORDER BY m.merchant
    """.trimIndent(),
).map { MerchantMapping(it.string("merchant"), it.string("category"), it.int("txns")) }

// ---------------------------------------------------------------------------
// Housekeeping
// ---------------------------------------------------------------------------

data class DataStats(
    val sms: Int,
    val txns: Int,
    val months: Int,
    val mappings: Int,
    val oldestMs: Long?,
    val newestMs: Long?,
)

fun dataStats(db: SqlDb): DataStats {
    val s = db.first("SELECT COUNT(*) AS n, MIN(date_ms) AS oldest, MAX(date_ms) AS newest FROM sms")
    val t = db.first("SELECT COUNT(*) AS n, COUNT(DISTINCT month) AS months FROM txn")
    val m = db.first("SELECT COUNT(*) AS n FROM merchant_category")
    return DataStats(
        sms = s?.int("n") ?: 0,
        txns = t?.int("n") ?: 0,
        months = t?.int("months") ?: 0,
        mappings = m?.int("n") ?: 0,
        oldestMs = s?.longOrNull("oldest"),
        newestMs = s?.longOrNull("newest"),
    )
}

data class ImportLogRow(
    val id: Long,
    val startedAt: Long,
    val finishedAt: Long?,
    val source: String,
    val fileName: String?,
    val scanned: Int,
    val bankSms: Int,
    val newSms: Int,
    val skippedOld: Int,
    val error: String?,
)

fun recentImports(db: SqlDb, limit: Int = 10): List<ImportLogRow> =
    db.query("SELECT * FROM import_log ORDER BY id DESC LIMIT ?", listOf(limit.toLong())).map {
        ImportLogRow(
            id = it.long("id"),
            startedAt = it.long("started_at"),
            finishedAt = it.longOrNull("finished_at"),
            source = it.string("source"),
            fileName = it.stringOrNull("file_name"),
            scanned = it.int("scanned"),
            bankSms = it.int("bank_sms"),
            newSms = it.int("new_sms"),
            skippedOld = it.int("skipped_old"),
            error = it.stringOrNull("error"),
        )
    }

/** Deletes every stored message and derived row. Settings (folder, rules) are kept unless asked. */
fun deleteAllData(db: SqlDb, keepSettings: Boolean) {
    withWriteLock {
        db.transaction {
            for (table in listOf("balance_gap", "txn", "sms", "month_state", "merchant_category", "import_log")) {
                db.run("DELETE FROM $table")
            }
            if (keepSettings) {
                db.run("DELETE FROM import_state WHERE key = ?", listOf(StateKeys.WATERMARK))
            } else {
                db.run("DELETE FROM import_state")
                db.run("DELETE FROM sender_choice")
                db.run("DELETE FROM user_category")
            }
        }
    }
}

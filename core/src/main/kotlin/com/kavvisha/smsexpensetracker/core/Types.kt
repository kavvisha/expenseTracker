package com.kavvisha.smsexpensetracker.core

/** Each enum keeps the string stored in SQLite and used in rules.json. */
enum class Direction(val id: String) {
    IN("in"), OUT("out");

    companion object {
        fun of(id: String?): Direction? = entries.firstOrNull { it.id == id }
    }
}

enum class AccountKind(val id: String) {
    CARD("card"), ACCOUNT("account");

    companion object {
        fun of(id: String?): AccountKind? = entries.firstOrNull { it.id == id }
    }
}

enum class TxnStatus(val id: String) {
    COUNTED("counted"), EXCLUDED("excluded"), REFUND("refund"), UNRECOGNISED("unrecognised");

    companion object {
        fun of(id: String?): TxnStatus? = entries.firstOrNull { it.id == id }
    }
}

enum class FxMethod(val id: String) {
    NONE("none"), BALANCE_DELTA("balance_delta"), ESTIMATED("estimated");

    companion object {
        fun of(id: String?): FxMethod? = entries.firstOrNull { it.id == id }
    }
}

enum class CategoryGroup(val id: String) {
    EVERYDAY("everyday"), CASH("cash"), LOAN("loan"), TRANSFER("transfer"),

    /** Shown, but left out of every total: e.g. paying off a credit card whose purchases were already counted. */
    NOT_SPENDING("not_spending");

    val counts: Boolean get() = this != NOT_SPENDING

    companion object {
        fun of(id: String?): CategoryGroup? = entries.firstOrNull { it.id == id }
    }
}

enum class CategorySource(val id: String) {
    USER("user"), RULE("rule"), ORIGINAL("original"), KEYWORD("keyword"), FOREIGN("foreign"), FALLBACK("fallback");

    companion object {
        fun of(id: String?): CategorySource? = entries.firstOrNull { it.id == id }
    }
}

/** Character offsets [start, end) into the original SMS body. */
data class Span(val start: Int, val end: Int)

/** Highlight offsets per extracted field. Keys: amount, currency, merchant, account, balance, match. */
typealias MatchSpans = Map<String, Span>

object SpanField {
    const val AMOUNT = "amount"
    const val CURRENCY = "currency"
    const val MERCHANT = "merchant"
    const val ACCOUNT = "account"
    const val BALANCE = "balance"
    const val MATCH = "match"
}

/** A message as stored in the `sms` table. */
data class SmsRecord(val id: String, val address: String, val dateMs: Long, val body: String)

/** Everything the app derived from one bank SMS (one row of the `txn` table). */
data class TxnRecord(
    val id: Long,
    val smsId: String,
    /** NULL = unrecognised. For ignored messages this is the ignore rule id. */
    var ruleId: String? = null,
    var bank: String? = null,
    var accountKey: String? = null,
    /** Display label, e.g. 'Amex 4862', 'NTB 1402', 'Sampath 0518'. */
    var account: String? = null,
    val dateMs: Long,
    val month: String,
    var merchant: String? = null,
    /** Normalised merchant used for user category mappings. */
    var merchantKey: String? = null,
    var currency: String? = null,
    var amountOrig: Double? = null,
    /** Signed for totals: refunds negative. Excluded rows keep a positive magnitude. */
    var amountLkr: Double? = null,
    var fxMethod: FxMethod? = null,
    var fxRate: Double? = null,
    var balanceAfter: Double? = null,
    var direction: Direction? = null,
    var status: TxnStatus = TxnStatus.UNRECOGNISED,
    var reason: String? = null,
    var category: String? = null,
    var categorySource: CategorySource? = null,
    var matchSpans: MatchSpans? = null,
    /** For refunds: the purchase it reverses. For duplicates: the message it duplicates. */
    var linkedSmsId: String? = null,
)

data class BalanceGapRecord(
    val accountKey: String,
    val account: String,
    val month: String,
    val fromTxn: Long,
    val toTxn: Long,
    val fromDateMs: Long,
    val toDateMs: Long,
    val expectedBalance: Double,
    val actualBalance: Double,
    /** actual - expected. Negative = money left the account without an SMS. */
    val gapLkr: Double,
)

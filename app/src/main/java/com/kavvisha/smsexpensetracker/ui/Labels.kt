package com.kavvisha.smsexpensetracker.ui

import com.kavvisha.smsexpensetracker.core.CategoryGroup
import com.kavvisha.smsexpensetracker.core.CategorySource
import com.kavvisha.smsexpensetracker.core.TxnStatus
import com.kavvisha.smsexpensetracker.core.rules.CompiledRules

private val REASONS = mapOf(
    "card_payment" to "Credit card payment",
    "own_transfer" to "Own-account transfer",
    "cash_advance" to "Cash advance to savings",
    "income" to "Income / credit",
    "duplicate_sms" to "Duplicate SMS (resent)",
    "duplicate_confirmation" to "Repeats an account debit",
    "otp" to "OTP / attempted transaction",
    "declined" to "Declined / failed",
    "promo" to "Promotion",
    "bill_reminder" to "Bill reminder",
    "loyalty" to "Loyalty points",
    "balance_enquiry_ad" to "Balance-enquiry message",
    "card_reversal" to "Card reversal",
    "reversal" to "Reversal",
    "fee_reversal" to "Fee refund",
)

fun reasonLabel(reason: String?): String {
    if (reason.isNullOrEmpty()) return ""
    return REASONS[reason] ?: reason.replace('_', ' ')
}

fun statusLabel(status: TxnStatus): String = when (status) {
    TxnStatus.COUNTED -> "Counted"
    TxnStatus.EXCLUDED -> "Excluded"
    TxnStatus.REFUND -> "Refunds"
    TxnStatus.UNRECOGNISED -> "Unrecognised"
}

fun categorySourceLabel(source: CategorySource): String = when (source) {
    CategorySource.USER -> "your correction"
    CategorySource.RULE -> "set by classification rule"
    CategorySource.ORIGINAL -> "same as the original purchase"
    CategorySource.KEYWORD -> "keyword match"
    CategorySource.FOREIGN -> "foreign-currency fallback"
    CategorySource.FALLBACK -> "default for this message type"
}

fun groupLabel(group: CategoryGroup): String = when (group) {
    CategoryGroup.EVERYDAY -> "Everyday spending"
    CategoryGroup.CASH -> "Cash"
    CategoryGroup.LOAN -> "Loans"
    CategoryGroup.TRANSFER -> "Transfers out"
    CategoryGroup.NOT_SPENDING -> "Not counted as spending"
}

fun groupDescription(group: CategoryGroup): String = when (group) {
    CategoryGroup.EVERYDAY -> "Shops, bills, food, fuel… counted in Everyday spending"
    CategoryGroup.CASH -> "Counted as cash withdrawals"
    CategoryGroup.LOAN -> "Counted as loan repayments"
    CategoryGroup.TRANSFER -> "Counted as transfers out"
    CategoryGroup.NOT_SPENDING -> "Shown, but left out of every total (e.g. paying off a credit card)"
}

/** True when transactions in this category are left out of the totals. */
fun isNotCounted(rules: CompiledRules, category: String?): Boolean =
    rules.categoryById[category ?: ""]?.group?.counts == false

fun categoryName(rules: CompiledRules, id: String?): String {
    if (id.isNullOrEmpty()) return "Uncategorised"
    return rules.categoryById[id]?.name ?: id
}

fun plural(n: Int, word: String) = "$n $word${if (n == 1) "" else "s"}"

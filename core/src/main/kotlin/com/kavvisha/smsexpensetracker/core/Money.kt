package com.kavvisha.smsexpensetracker.core

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.roundToLong

private val EPSILON = Math.ulp(1.0)
private val AMOUNT_TEXT = Regex("^-?\\d+(\\.\\d+)?$")

/** Rounds to cents, avoiding binary float drift in sums. */
fun round2(n: Double): Double = Math.round((n + EPSILON) * 100) / 100.0

fun toCents(n: Double): Long = Math.round(n * 100)

/** Parses '1,380,443.96' / '750' / '-12.5' → number, or null. */
fun parseAmount(text: String?): Double? {
    if (text == null) return null
    val cleaned = text.filterNot { it == ',' || it.isWhitespace() }
    if (!AMOUNT_TEXT.matches(cleaned)) return null
    return cleaned.toDouble()
}

/** '1,380,443.96' (locale-independent). */
fun formatNumber(n: Double, decimals: Int = 2): String {
    val negative = n < 0
    val fixed = BigDecimal(abs(n)).setScale(decimals, RoundingMode.HALF_UP).toPlainString()
    val int = fixed.substringBefore('.')
    val frac = if (fixed.contains('.')) fixed.substringAfter('.') else ""
    val grouped = StringBuilder()
    for ((i, ch) in int.withIndex()) {
        if (i > 0 && (int.length - i) % 3 == 0) grouped.append(',')
        grouped.append(ch)
    }
    val sign = if (negative && (grouped.any { it != '0' && it != ',' } || frac.any { it != '0' })) "-" else ""
    return sign + grouped + (if (frac.isNotEmpty()) ".$frac" else "")
}

fun formatNumber(n: Long): String = formatNumber(n.toDouble(), 0)

fun formatNumber(n: Int): String = formatNumber(n.toDouble(), 0)

/** 'LKR 1,380,443.96' */
fun formatMoney(n: Double, currency: String = "LKR", decimals: Int = 2): String {
    val sign = if (n < 0) "−" else ""
    return "$sign$currency ${formatNumber(abs(n), decimals)}"
}

/** Compact total for list rows: 'LKR 245,300' */
fun formatMoneyShort(n: Double, currency: String = "LKR"): String =
    formatMoney(Math.round(n).toDouble(), currency, 0)

/** Number as JavaScript prints it in a template string (integers without '.0'). */
internal fun jsNumber(n: Double): String =
    if (n == Math.rint(n) && abs(n) < 1e15) n.roundToLong().toString() else n.toString()

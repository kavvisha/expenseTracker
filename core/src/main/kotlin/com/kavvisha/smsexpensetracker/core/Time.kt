package com.kavvisha.smsexpensetracker.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * Date helpers pinned to Asia/Colombo (UTC+05:30, no DST since 2006).
 * A fixed offset avoids depending on the device's time-zone database.
 */
const val COLOMBO_OFFSET_MINUTES = 330
const val MINUTE_MS = 60_000L
const val DAY_MS = 86_400_000L

private val COLOMBO: ZoneOffset = ZoneOffset.ofTotalSeconds(COLOMBO_OFFSET_MINUTES * 60)

private val MONTHS = listOf(
    "January", "February", "March", "April", "May", "June",
    "July", "August", "September", "October", "November", "December",
)
private val WEEKDAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

private fun local(ms: Long): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), COLOMBO)

private fun pad(n: Int) = if (n < 10) "0$n" else n.toString()

/** 'YYYY-MM' in Colombo time. */
fun monthOf(ms: Long): String {
    val d = local(ms)
    return "${d.year}-${pad(d.monthValue)}"
}

/** 'YYYY-MM-DD' in Colombo time. */
fun dayOf(ms: Long): String {
    val d = local(ms)
    return "${d.year}-${pad(d.monthValue)}-${pad(d.dayOfMonth)}"
}

private fun splitMonth(month: String): Pair<Int, Int>? {
    val parts = month.split('-')
    val y = parts.getOrNull(0)?.toIntOrNull() ?: return null
    val m = parts.getOrNull(1)?.toIntOrNull() ?: return null
    return y to m
}

/** 'October 2026' */
fun monthLabel(month: String): String {
    val (y, m) = splitMonth(month) ?: return month
    return "${MONTHS.getOrNull(m - 1) ?: month} $y"
}

/** 'Oct 2026' */
fun monthShortLabel(month: String): String {
    val (y, m) = splitMonth(month) ?: return month
    return "${(MONTHS.getOrNull(m - 1) ?: "").take(3)} $y"
}

/** '14:05' */
fun formatTime(ms: Long): String {
    val d = local(ms)
    return "${pad(d.hour)}:${pad(d.minute)}"
}

/** '14 Mar' */
fun formatDayMonth(ms: Long): String {
    val d = local(ms)
    return "${d.dayOfMonth} ${MONTHS[d.monthValue - 1].take(3)}"
}

/** 'Mon 27 Oct' */
fun formatDayHeader(ms: Long): String {
    val d = local(ms)
    return "${WEEKDAYS[d.dayOfWeek.value - 1]} ${d.dayOfMonth} ${MONTHS[d.monthValue - 1].take(3)}"
}

/** '27 Oct 2026, 14:05' */
fun formatDateTime(ms: Long): String {
    val d = local(ms)
    return "${d.dayOfMonth} ${MONTHS[d.monthValue - 1].take(3)} ${d.year}, ${formatTime(ms)}"
}

/** 00:00 Colombo time on the given date (month is 1-based). */
fun dayStart(year: Int, month: Int, day: Int): Long =
    LocalDate.of(year, month, day).atStartOfDay().toInstant(COLOMBO).toEpochMilli()

/** 00:00 Colombo time of the day that contains ms. */
fun startOfDay(ms: Long): Long = local(ms).toLocalDate().atStartOfDay().toInstant(COLOMBO).toEpochMilli()

/** The last millisecond of the Colombo day that contains ms. */
fun endOfDay(ms: Long): Long = startOfDay(ms) + DAY_MS - 1

/** Colombo calendar date of ms as (year, month 1-12, day). */
fun colomboDate(ms: Long): Triple<Int, Int, Int> {
    val d = local(ms)
    return Triple(d.year, d.monthValue, d.dayOfMonth)
}

/** '12 Nov 2026' */
fun formatDate(ms: Long): String {
    val d = local(ms)
    return "${d.dayOfMonth} ${MONTHS[d.monthValue - 1].take(3)} ${d.year}"
}

/** Every 'YYYY-MM' from a to b inclusive (empty when b is before a). */
fun monthsBetween(a: String, b: String): List<String> {
    val (ya, ma) = splitMonth(a) ?: return emptyList()
    val (yb, mb) = splitMonth(b) ?: return emptyList()
    val out = mutableListOf<String>()
    var y = ya
    var m = ma
    while (y < yb || (y == yb && m <= mb)) {
        out.add("$y-${pad(m)}")
        m++
        if (m > 12) {
            m = 1
            y++
        }
    }
    return out
}

/** Whole months between two 'YYYY-MM' strings (b - a). */
fun monthDistance(a: String, b: String): Int {
    val (ya, ma) = splitMonth(a) ?: return 0
    val (yb, mb) = splitMonth(b) ?: return 0
    return (yb - ya) * 12 + (mb - ma)
}

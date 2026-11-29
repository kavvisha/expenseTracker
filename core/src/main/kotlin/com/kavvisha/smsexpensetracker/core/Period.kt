package com.kavvisha.smsexpensetracker.core

import java.time.Instant
import java.time.ZoneOffset

/** Inclusive range of epoch milliseconds, on Colombo day boundaries. */
data class DateRange(val fromMs: Long, val toMs: Long) {
    val fromMonth: String get() = monthOf(fromMs)
    val toMonth: String get() = monthOf(toMs)
}

/**
 * A period for the spending-by-category view. "Last N months" runs from the
 * first day of the month N-1 months ago up to today, so it always includes
 * the current month (Last 3 months on 12 Nov = 1 Sep – 12 Nov).
 */
sealed class Period {
    /** Stable text form, for saving the user's choice. */
    abstract val id: String
    abstract val label: String

    abstract fun range(now: Long): DateRange

    data object ThisYear : Period() {
        override val id = "this_year"
        override val label = "This year"
        override fun range(now: Long): DateRange {
            val (y, _, _) = colomboDate(now)
            return DateRange(dayStart(y, 1, 1), endOfDay(now))
        }
    }

    data object LastYear : Period() {
        override val id = "last_year"
        override val label = "Last year"
        override fun range(now: Long): DateRange {
            val (y, _, _) = colomboDate(now)
            return DateRange(dayStart(y - 1, 1, 1), dayStart(y, 1, 1) - 1)
        }
    }

    data class LastMonths(val months: Int) : Period() {
        init {
            require(months >= 1) { "months must be at least 1" }
        }
        override val id get() = "last_months:$months"
        override val label get() = "Last $months months"
        override fun range(now: Long): DateRange {
            val (y, m, _) = colomboDate(now)
            val back = (y * 12 + (m - 1)) - (months - 1)
            return DateRange(dayStart(back / 12, back % 12 + 1, 1), endOfDay(now))
        }
    }

    /** Whole days chosen by the user, inclusive. */
    data class Custom(val fromDayMs: Long, val toDayMs: Long) : Period() {
        override val id get() = "custom:$fromDayMs:$toDayMs"
        override val label = "Custom"
        override fun range(now: Long): DateRange {
            val a = startOfDay(minOf(fromDayMs, toDayMs))
            val b = endOfDay(maxOf(fromDayMs, toDayMs))
            return DateRange(a, b)
        }
    }

    companion object {
        /** Months offered as "Last N months" presets. */
        val LAST_MONTH_CHOICES = 2..11

        fun parse(id: String?): Period? {
            if (id == null) return null
            return when {
                id == ThisYear.id -> ThisYear
                id == LastYear.id -> LastYear
                id.startsWith("last_months:") -> id.substringAfter(':').toIntOrNull()?.takeIf { it >= 1 }?.let { LastMonths(it) }
                id.startsWith("custom:") -> {
                    val parts = id.split(':')
                    val a = parts.getOrNull(1)?.toLongOrNull()
                    val b = parts.getOrNull(2)?.toLongOrNull()
                    if (a != null && b != null) Custom(a, b) else null
                }
                else -> null
            }
        }

        /** A date picked in Material's date pickers (UTC midnight of that date) as a Colombo day start. */
        fun pickerDateToDayStart(utcMidnightMs: Long): Long {
            val d = Instant.ofEpochMilli(utcMidnightMs).atZone(ZoneOffset.UTC).toLocalDate()
            return dayStart(d.year, d.monthValue, d.dayOfMonth)
        }

        /** The other way round, to pre-select a Colombo day in a date picker. */
        fun dayToPickerDate(ms: Long): Long {
            val (y, m, d) = colomboDate(ms)
            return java.time.LocalDate.of(y, m, d).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        }
    }
}

/** '1 Jan – 12 Nov 2026', or '1 Sep 2025 – 12 Nov 2026' across years. */
fun rangeLabel(r: DateRange): String {
    val (ya, _, _) = colomboDate(r.fromMs)
    val (yb, _, _) = colomboDate(r.toMs)
    val to = formatDate(r.toMs)
    val from = formatDate(r.fromMs)
    return if (ya == yb) "${from.substringBeforeLast(' ')} – $to" else "$from – $to"
}

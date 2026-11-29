package com.kavvisha.smsexpensetracker.core

import com.kavvisha.smsexpensetracker.core.db.ImportMode
import com.kavvisha.smsexpensetracker.core.db.importBackup
import com.kavvisha.smsexpensetracker.core.db.monthSummaries
import com.kavvisha.smsexpensetracker.core.db.periodSummary
import com.kavvisha.smsexpensetracker.core.db.periodTransactions
import com.kavvisha.smsexpensetracker.core.rules.builtinRules
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PeriodTest {
    /** 12 Nov 2026, 15:00 in Colombo. */
    private val now = dayStart(2026, 11, 12) + 15 * 60 * MINUTE_MS
    private val endOfToday = dayStart(2026, 11, 13) - 1

    @Test
    fun colomboDayBoundaries() {
        assertEquals(utc(2026, 11, 11, 18, 30), dayStart(2026, 11, 12)) // 00:00 Colombo = 18:30 UTC the day before
        assertEquals(dayStart(2026, 11, 12), startOfDay(now))
        assertEquals(endOfToday, endOfDay(now))
        assertEquals("12 Nov 2026", formatDate(now))
        assertEquals(listOf("2025-11", "2025-12", "2026-01"), monthsBetween("2025-11", "2026-01"))
        assertTrue(monthsBetween("2026-02", "2026-01").isEmpty())
    }

    @Test
    fun presetRanges() {
        assertEquals(DateRange(dayStart(2026, 1, 1), endOfToday), Period.ThisYear.range(now))
        assertEquals(DateRange(dayStart(2025, 1, 1), dayStart(2026, 1, 1) - 1), Period.LastYear.range(now))
        assertEquals(DateRange(dayStart(2026, 10, 1), endOfToday), Period.LastMonths(2).range(now))
        assertEquals(DateRange(dayStart(2026, 9, 1), endOfToday), Period.LastMonths(3).range(now))
        assertEquals(DateRange(dayStart(2026, 1, 1), endOfToday), Period.LastMonths(11).range(now))
        // Across a year boundary: 15 Feb 2026, last 4 months starts 1 Nov 2025.
        val feb = dayStart(2026, 2, 15) + 9 * 60 * MINUTE_MS
        assertEquals(dayStart(2025, 11, 1), Period.LastMonths(4).range(feb).fromMs)
        // Custom ranges cover whole days, in either order.
        val custom = Period.Custom(dayStart(2026, 10, 20), dayStart(2026, 10, 5)).range(now)
        assertEquals(DateRange(dayStart(2026, 10, 5), dayStart(2026, 10, 21) - 1), custom)
    }

    @Test
    fun presetsRoundTripAndLabels() {
        for (p in listOf(Period.ThisYear, Period.LastYear, Period.LastMonths(6), Period.Custom(1L, 2L))) {
            assertEquals(p, Period.parse(p.id))
        }
        assertNull(Period.parse("last_months:0"))
        assertNull(Period.parse("nonsense"))
        assertEquals("Last 6 months", Period.LastMonths(6).label)
        assertEquals(2..11, Period.LAST_MONTH_CHOICES)
        assertEquals("1 Jan – 12 Nov 2026", rangeLabel(Period.ThisYear.range(now)))
        assertEquals("1 Dec 2025 – 12 Nov 2026", rangeLabel(Period.LastMonths(12).range(now)))
    }

    @Test
    fun datePickerDatesMapToColomboDays() {
        val picked = utc(2026, 10, 5) // the picker's UTC midnight for 5 Oct
        assertEquals(dayStart(2026, 10, 5), Period.pickerDateToDayStart(picked))
        assertEquals(picked, Period.dayToPickerDate(dayStart(2026, 10, 5) + 23 * 60 * MINUTE_MS))
    }
}

class PeriodSummaryTest {
    private val rules = builtinRules()
    private lateinit var db: JdbcSqlDb
    private val sep = utc(2026, 9, 5, 5)
    private val oct = utc(2026, 10, 5, 5)

    @Before
    fun open() {
        db = JdbcSqlDb()
        val msgs = listOf(
            Msg("NationsSMS", sep, card("1,000.00", "KEELLS SUPER", "100,000.00")),
            Msg("NationsSMS", sep + DAY_MS, card("2,500.00", "UBER EATS", "97,500.00")),
            Msg("NationsSMS", sep + 2 * DAY_MS, cardReversal("1,000.00", "KEELLS SUPER", "98,500.00")),
            Msg("NationsSMS", sep + 3 * DAY_MS, "Loan Recovery was performed on your Account No. $NTB_ACCT for LKR 45,000.00 DR"),
            Msg("NationsSMS", sep + 4 * DAY_MS, "Salary was performed on your Account No. $NTB_ACCT for LKR 250,000.00 CR"),
            Msg("NationsSMS", oct, card("750.00", "SPAR GALLE", "97,750.00")),
            Msg("NationsSMS", oct + DAY_MS, card("3,000.00", "MR LANKA TRADERS", "94,750.00")),
            Msg("NationsSMS", oct + 2 * DAY_MS, "ATM Withdrawal was performed on your Account No. $NTB_ACCT for LKR 10,000.00 DR"),
        )
        importBackup(db, rules, bytesSource(backupXml(msgs).toByteArray()), ImportMode.FILE)
    }

    @After
    fun close() = db.close()

    @Test
    fun aPeriodAddsUpItsMonths() {
        val range = DateRange(dayStart(2026, 9, 1), dayStart(2026, 11, 1) - 1)
        val s = periodSummary(db, rules, range)
        val months = monthSummaries(db, rules)
        assertEquals(months.sumOf { it.total }, s.total, 0.005)
        assertEquals(months.sumOf { it.everyday }, s.everyday, 0.005)
        assertEquals(s.total, s.everyday + s.cash + s.loans + s.transfers, 0.005)
        assertEquals(s.total, s.byCategory.sumOf { it.total }, 0.005)
        assertEquals(months.sumOf { it.txnCount }, s.txnCount)
        // 1,000 − 1,000 refund + 2,500 + 45,000 loan + 750 + 3,000 + 10,000 cash
        assertEquals(61250.0, s.total, 0.0)
        assertEquals(45000.0, s.loans, 0.0)
        assertEquals(10000.0, s.cash, 0.0)
        assertEquals(listOf("2026-09" to 47500.0, "2026-10" to 13750.0), s.byMonth.map { it.month to it.total })
        assertEquals("loans", s.byCategory.first().category)
        assertEquals(1, s.guessedVendors) // MR LANKA TRADERS
        assertEquals(sep, s.dataFromMs)
    }

    @Test
    fun boundariesAreInclusiveToTheMillisecond() {
        val spar = periodSummary(db, rules, DateRange(oct, oct)) // exactly one message
        assertEquals(750.0, spar.total, 0.0)
        assertEquals(1, spar.txnCount)
        assertEquals(0, periodSummary(db, rules, DateRange(oct + 1, oct + DAY_MS - 1)).txnCount)
        // Months with no spending still appear, as zero.
        val wide = periodSummary(db, rules, DateRange(dayStart(2026, 8, 1), dayStart(2026, 12, 1) - 1))
        assertEquals(listOf("2026-08", "2026-09", "2026-10", "2026-11"), wide.byMonth.map { it.month })
        assertEquals(0.0, wide.byMonth.first().total, 0.0)
    }

    @Test
    fun categoryDrillDownListsItsTransactions() {
        val range = DateRange(dayStart(2026, 9, 1), dayStart(2026, 11, 1) - 1)
        val groceries = periodTransactions(db, range, "groceries")
        assertEquals(listOf("SPAR GALLE", "KEELLS SUPER", "KEELLS SUPER"), groceries.map { it.txn.merchant })
        assertEquals(listOf(TxnStatus.COUNTED, TxnStatus.REFUND, TxnStatus.COUNTED), groceries.map { it.txn.status })
        val s = periodSummary(db, rules, range)
        assertEquals(s.byCategory.single { it.category == "groceries" }.total, groceries.sumOf { it.txn.amountLkr ?: 0.0 }, 0.005)
        assertTrue(periodTransactions(db, range, null).isEmpty())
    }
}

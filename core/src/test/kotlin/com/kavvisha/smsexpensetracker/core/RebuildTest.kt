package com.kavvisha.smsexpensetracker.core

import com.kavvisha.smsexpensetracker.core.rules.builtinRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

/** Epoch ms for a UTC wall-clock time (month is 1-based). */
fun utc(year: Int, month: Int, day: Int, hour: Int = 0, minute: Int = 0): Long =
    LocalDateTime.of(year, month, day, hour, minute).toInstant(ZoneOffset.UTC).toEpochMilli()

fun sms(address: String, body: String, dateMs: Long) = SmsRecord(smsId(address, dateMs, body), address, dateMs, body)

fun card(amount: String, merchant: String, balance: String, cur: String = "LKR") =
    "Transaction Approved on your Card $CARD for $cur $amount at $merchant Available Bal LKR $balance  Call 0114315315 for any inquiry."

fun cardReversal(amount: String, merchant: String, balance: String) =
    "Transaction Reversal Accepted on your Card $CARD for LKR $amount at $merchant Available Bal LKR $balance  Call 0114315315 for any inquiry."

fun account(desc: String, amount: String, dir: String) =
    "$desc was performed on your Account No. $NTB_ACCT for LKR $amount $dir"

class RebuildTest {
    private val rules = builtinRules()
    private val t0 = utc(2026, 10, 10, 4, 30) // 10 Oct 2026 10:00 Colombo
    private fun at(minutes: Int) = t0 + minutes * MINUTE_MS

    private class Run(val out: RebuildOutput) {
        private val bySms = out.txns.associateBy { it.smsId }
        fun of(m: SmsRecord): TxnRecord = bySms.getValue(m.id)
    }

    private fun run(messages: List<SmsRecord>, userMap: Map<String, String> = emptyMap()) = Run(rebuild(messages, rules, userMap))

    @Test
    fun exactlyOneRowPerSmsOrderedByDate() {
        val messages = listOf(
            sms("NationsSMS", card("750.00", "SPAR GALLE", "1380443.96"), at(10)),
            sms("NationsSMS", "Your One Time Password is 123456", at(5)),
            sms("NationsSMS", "Something new from the bank", at(1)),
        )
        val txns = run(messages).out.txns
        assertEquals(listOf(TxnStatus.UNRECOGNISED, TxnStatus.EXCLUDED, TxnStatus.COUNTED), txns.map { it.status })
        assertEquals(listOf(1L, 2L, 3L), txns.map { it.id })
        assertEquals("otp", txns[1].reason)
        assertEquals("2026-10", txns[2].month)
        assertEquals(750.0, txns[2].amountLkr!!, 0.0)
        assertEquals("groceries", txns[2].category)
        assertEquals("Amex 9001", txns[2].account)
    }

    @Test
    fun identicalResendWithin15MinutesIsADuplicate() {
        val body = card("750.00", "SPAR GALLE", "1380443.96")
        val first = sms("NationsSMS", body, at(0))
        val resend = sms("NationsSMS", body, at(14))
        val later = sms("NationsSMS", body, at(14 + 16))
        val r = run(listOf(first, resend, later))
        assertEquals(TxnStatus.COUNTED, r.of(first).status)
        assertEquals(TxnStatus.EXCLUDED, r.of(resend).status)
        assertEquals("duplicate_sms", r.of(resend).reason)
        assertEquals(first.id, r.of(resend).linkedSmsId)
        assertEquals(TxnStatus.COUNTED, r.of(later).status)
    }

    @Test
    fun transferConfirmationRepeatingADebitIsDroppedKeepingItsPayee() {
        val debit = sms("NationsSMS", account("Bill Payment", "2,500.00", "DR"), at(0))
        val confirm = sms("NationsSMS", "Your bill Payment made from $NTB_ACCT to DIALOG AXIATA for LKR 2,500.00 was successful.", at(2))
        val lonely = sms("NationsSMS", "Funds successfully transferred! From $NTB_ACCT to 8001XXXX5555 for LKR 9,000.00", at(120))
        val r = run(listOf(debit, confirm, lonely))
        assertEquals(TxnStatus.EXCLUDED, r.of(confirm).status)
        assertEquals("duplicate_confirmation", r.of(confirm).reason)
        assertEquals(debit.id, r.of(confirm).linkedSmsId)
        assertEquals(TxnStatus.COUNTED, r.of(debit).status)
        assertEquals("Bill Payment · DIALOG AXIATA", r.of(debit).merchant)
        assertEquals("utilities", r.of(debit).category)
        assertEquals(TxnStatus.COUNTED, r.of(lonely).status)
        assertEquals(9000.0, r.of(lonely).amountLkr!!, 0.0)
        assertEquals("transfers_out", r.of(lonely).category)
    }

    @Test
    fun foreignCardSpendConvertsFromTheDropInAvailableBalance() {
        val lkr = sms("NationsSMS", card("750.00", "SPAR GALLE", "1,380,443.96"), at(0))
        val usd = sms("NationsSMS", card("20.00", "ANTHROPIC", "1,374,443.96", "USD"), at(60))
        val r = run(listOf(lkr, usd))
        val t = r.of(usd)
        assertEquals(20.0, t.amountOrig!!, 0.0)
        assertEquals("USD", t.currency)
        assertEquals(6000.0, t.amountLkr!!, 0.0)
        assertEquals(FxMethod.BALANCE_DELTA, t.fxMethod)
        assertEquals(300.0, t.fxRate!!, 0.0)
        assertTrue(r.out.gaps.isEmpty())
    }

    @Test
    fun estimatesFromTheMonthMedianWhenTheBalanceDropIsUnusable() {
        val a = sms("NationsSMS", card("750.00", "SPAR GALLE", "100,000.00"), at(0))
        val b = sms("NationsSMS", card("10.00", "OPENAI", "97,000.00", "USD"), at(10)) // rate 300
        val c = sms("NationsSMS", card("10.00", "OPENAI", "96,000.00", "USD"), at(20)) // rate 100 → implausible
        val r = run(listOf(a, b, c))
        assertEquals(FxMethod.BALANCE_DELTA, r.of(b).fxMethod)
        assertEquals(FxMethod.ESTIMATED, r.of(c).fxMethod)
        assertEquals(300.0, r.of(c).fxRate!!, 0.0)
        assertEquals(3000.0, r.of(c).amountLkr!!, 0.0)
    }

    @Test
    fun refundsNetAgainstTheOriginalCategory() {
        val buy = sms("NationsSMS", card("750.00", "SPAR GALLE", "1,380,443.96"), at(0))
        val rev = sms("NationsSMS", cardReversal("750.00", "SPAR GALLE", "1,381,193.96"), at(60))
        val r = run(listOf(buy, rev), mapOf("SPAR GALLE" to "restaurants"))
        assertEquals("restaurants", r.of(buy).category)
        assertEquals(CategorySource.USER, r.of(buy).categorySource)
        assertEquals(750.0, r.of(buy).amountLkr!!, 0.0)
        assertEquals(TxnStatus.REFUND, r.of(rev).status)
        assertEquals(-750.0, r.of(rev).amountLkr!!, 0.0)
        assertEquals("restaurants", r.of(rev).category)
        assertEquals(buy.id, r.of(rev).linkedSmsId)
        assertTrue(r.out.gaps.isEmpty())
    }

    @Test
    fun flagsABalanceGapBetweenConsecutiveAlerts() {
        val a = sms("NationsSMS", card("1,000.00", "KEELLS", "50,000.00"), at(0))
        val b = sms("NationsSMS", card("500.00", "KEELLS", "37,100.00"), utc(2026, 10, 16, 6)) // expected 49,500.00
        val r = run(listOf(a, b))
        val gap = r.out.gaps.single()
        assertEquals("Amex 9001", gap.account)
        assertEquals("2026-10", gap.month)
        assertEquals(r.of(a).id, gap.fromTxn)
        assertEquals(r.of(b).id, gap.toTxn)
        assertEquals(49500.0, gap.expectedBalance, 0.0)
        assertEquals(37100.0, gap.actualBalance, 0.0)
        assertEquals(-12400.0, gap.gapLkr, 0.0)
    }

    @Test
    fun alertsWithoutABalanceCountBetweenTwoBalances() {
        val a = sms("NationsSMS", card("1,000.00", "KEELLS", "50,000.00"), at(0))
        val pay = sms("NationsSMS", "Thank you for your payment of LKR 20,000.00 made to Card ending 9001.", at(5))
        val b = sms("NationsSMS", card("500.00", "KEELLS", "69,500.00"), at(10))
        val r = run(listOf(a, pay, b))
        assertEquals(TxnStatus.EXCLUDED, r.of(pay).status)
        assertEquals("card_payment", r.of(pay).reason)
        assertEquals("ntb:card:9001", r.of(pay).accountKey)
        assertTrue(r.out.gaps.isEmpty())
    }

    @Test
    fun fingerprintsOnlyChangeForMonthsWhoseTransactionsChanged() {
        val oct = sms("NationsSMS", card("750.00", "SPAR GALLE", "1,380,443.96"), at(0))
        val nov = sms("NationsSMS", card("10.00", "SPAR GALLE", "1,380,433.96"), utc(2026, 11, 2))
        val before = run(listOf(oct, nov)).out.monthFingerprints
        assertEquals(before, run(listOf(nov, oct)).out.monthFingerprints)
        val extra = sms("NationsSMS", card("5.00", "SPAR GALLE", "1,380,428.96"), utc(2026, 11, 3))
        val after = run(listOf(oct, nov, extra)).out.monthFingerprints
        assertEquals(before["2026-10"], after["2026-10"])
        assertNotEquals(before["2026-11"], after["2026-11"])
        // Re-categorising is not an import change.
        assertEquals(before, run(listOf(oct, nov), mapOf("SPAR GALLE" to "fuel")).out.monthFingerprints)
    }
}

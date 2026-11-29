package com.kavvisha.smsexpensetracker.core

import com.kavvisha.smsexpensetracker.core.db.ByteSource
import com.kavvisha.smsexpensetracker.core.db.ImportMode
import com.kavvisha.smsexpensetracker.core.db.ImportResult
import com.kavvisha.smsexpensetracker.core.db.clearMerchantCategory
import com.kavvisha.smsexpensetracker.core.db.deleteAllData
import com.kavvisha.smsexpensetracker.core.db.first
import com.kavvisha.smsexpensetracker.core.db.importBackup
import com.kavvisha.smsexpensetracker.core.db.monthSummaries
import com.kavvisha.smsexpensetracker.core.db.monthTransactions
import com.kavvisha.smsexpensetracker.core.db.allVendors
import com.kavvisha.smsexpensetracker.core.db.guessedVendorCount
import com.kavvisha.smsexpensetracker.core.db.monthVendors
import com.kavvisha.smsexpensetracker.core.db.monthVerifiedAt
import com.kavvisha.smsexpensetracker.core.db.rebuildAll
import com.kavvisha.smsexpensetracker.core.db.saveRulesOverride
import com.kavvisha.smsexpensetracker.core.db.setMerchantCategory
import com.kavvisha.smsexpensetracker.core.db.setMonthVerified
import com.kavvisha.smsexpensetracker.core.rules.RulesError
import com.kavvisha.smsexpensetracker.core.rules.builtinRules
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream

data class Msg(val address: String, val date: Long, val body: String, val type: String = "1")

private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    .replace("\"", "&quot;").replace("'", "&apos;").replace("\n", "&#10;")

/** Builds a backup file the way SMS Backup & Restore does (newest first). */
fun backupXml(messages: List<Msg>): String {
    val rows = messages.sortedByDescending { it.date }.map {
        """  <sms protocol="0" address="${esc(it.address)}" date="${it.date}" type="${it.type}" subject="null" body="${esc(it.body)}" read="1" status="-1" />"""
    }
    return "<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>\n<allsms count=\"${rows.size}\">\n${rows.joinToString("\n")}\n</allsms>\n"
}

fun bytesSource(bytes: ByteArray, name: String = "sms-backup.xml") = object : ByteSource {
    override val name = name
    override val size = bytes.size.toLong()
    override fun open(): InputStream = ByteArrayInputStream(bytes)
}

class ImportTest {
    private val rules = builtinRules()
    private lateinit var db: JdbcSqlDb

    private val sep = utc(2026, 9, 5, 5) // 5 Sep 2026
    private val oct = utc(2026, 10, 5, 5)

    @Before
    fun open() {
        db = JdbcSqlDb()
    }

    @After
    fun close() = db.close()

    private fun imp(xml: String, mode: ImportMode = ImportMode.FILE): ImportResult =
        importBackup(db, rules, bytesSource(xml.toByteArray(Charsets.UTF_8)), mode)

    /** Two months of mixed traffic covering every status. */
    private fun baseMessages(): MutableList<Msg> = mutableListOf(
        Msg("NationsSMS", sep, card("1,000.00", "KEELLS SUPER", "100,000.00")),
        Msg("NationsSMS", sep + 3 * MINUTE_MS, card("1,000.00", "KEELLS SUPER", "100,000.00")), // resend
        Msg("NationsSMS", sep + DAY_MS, card("20.00", "ANTHROPIC", "94,000.00", "USD")), // 300/USD
        Msg("NationsSMS", sep + 2 * DAY_MS, cardReversal("1,000.00", "KEELLS SUPER", "95,000.00")),
        Msg("NationsSMS", sep + 3 * DAY_MS, "Thank you for your payment of LKR 6,000.00 made to Card ending 9001."),
        Msg("NationsSMS", sep + 4 * DAY_MS, card("2,500.00", "CARGILLS FOOD CITY", "91,000.00")), // gap: expected 98,500
        Msg("NationsSMS", sep + 5 * DAY_MS, "Salary was performed on your Account No. $NTB_ACCT for LKR 250,000.00 CR"),
        Msg("NationsSMS", sep + 6 * DAY_MS, "Loan Recovery was performed on your Account No. $NTB_ACCT for LKR 45,000.00 DR"),
        Msg("NationsSMS", sep + 7 * DAY_MS, "Your One Time Password is 552211 for Trx Attempted at DARAZ"),
        Msg("NationsSMS", sep + 8 * DAY_MS, "We have upgraded our mobile app. Update today!"),
        Msg("SAMPATHTXN", sep + 9 * DAY_MS, "LKR 5,000.00 debited from AC $SAMPATH_ACCT TFR Vishwa 14/09/2026 09:10:11 To Inq call 0112303050"),
        Msg("8822", sep + 9 * DAY_MS + MINUTE_MS, "BAL", type = "2"), // sent by the user: ignored
        Msg("Amma", sep + 10 * DAY_MS, "Call me when you get home"), // personal: never stored
        Msg("HNB", oct, sample("hnb_debit").body),
        Msg("NationsSMS", oct + DAY_MS, card("750.00", "SPAR GALLE", "90,250.00")),
        Msg("NationsSMS", oct + 2 * DAY_MS, "ATM Withdrawal was performed on your Account No. $NTB_ACCT for LKR 10,000.00 DR"),
    )

    @Test
    fun storesOnlyReceivedBankMessagesAndDerivesOneRowPerMessage() {
        val r = imp(backupXml(baseMessages()))
        assertEquals(16, r.scanned)
        assertEquals(14, r.bankSms)
        assertEquals(14, r.newSms)
        assertFalse(db.query("SELECT address FROM sms").any { it.string("address") == "Amma" })
        assertEquals(14, db.query("SELECT id FROM txn").size)
    }

    @Test
    fun reImportingTheSameFileCreatesZeroNewTransactions() {
        val xml = backupXml(baseMessages())
        imp(xml)
        val before = db.query("SELECT * FROM txn ORDER BY id")
        val again = imp(xml, ImportMode.FULL)
        assertEquals(0, again.newSms)
        assertEquals(before, db.query("SELECT * FROM txn ORDER BY id"))
    }

    @Test
    fun aNewerBackupOnlyAddsMessagesAfterTheWatermark() {
        val base = baseMessages()
        val watermark = imp(backupXml(base)).watermarkMs!!
        val lateArrival = Msg("NationsSMS", watermark - 3 * DAY_MS, card("99.00", "OLD SHOP", "1.00"))
        val fresh = Msg("NationsSMS", watermark + DAY_MS, card("100.00", "SPAR GALLE", "80,150.00"))
        val second = imp(backupXml(base + lateArrival + fresh), ImportMode.FOLDER)
        assertEquals(1, second.newSms)
        assertTrue(second.skippedOld > 0)
        assertEquals(fresh.date, second.watermarkMs)
        assertFalse(db.query("SELECT body FROM sms").any { it.string("body").contains("OLD SHOP") })
        // A full import still backfills it.
        assertEquals(1, imp(backupXml(base + lateArrival + fresh), ImportMode.FULL).newSms)
    }

    @Test
    fun monthTotalsEqualCountedPlusRefundsAndEverySmsIsInExactlyOneList() {
        imp(backupXml(baseMessages()))
        val summaries = monthSummaries(db, rules)
        assertEquals(listOf("2026-10", "2026-09"), summaries.map { it.month })
        val smsCount = db.first("SELECT COUNT(*) AS n FROM sms")!!.int("n")
        var rows = 0
        for (s in summaries) {
            val txns = monthTransactions(db, s.month)
            rows += txns.size
            val counted = txns.filter { it.txn.status == TxnStatus.COUNTED }.sumOf { it.txn.amountLkr ?: 0.0 }
            val refunds = txns.filter { it.txn.status == TxnStatus.REFUND }.sumOf { it.txn.amountLkr ?: 0.0 }
            assertEquals(counted + refunds, s.total, 0.005)
            assertEquals(s.total, s.everyday + s.cash + s.loans + s.transfers, 0.005)
        }
        assertEquals(smsCount, rows)

        val sepSummary = summaries.single { it.month == "2026-09" }
        // 1,000 + 6,000 (USD 20 via balance drop) − 1,000 refund + 2,500 + 45,000 loan + 5,000 transfer
        assertEquals(58500.0, sepSummary.total, 0.0)
        assertEquals(8500.0, sepSummary.everyday, 0.0)
        assertEquals(45000.0, sepSummary.loans, 0.0)
        assertEquals(5000.0, sepSummary.transfers, 0.0)
        assertEquals(1, sepSummary.unrecognised)
        assertEquals(1, sepSummary.gaps)
        val octSummary = summaries.single { it.month == "2026-10" }
        assertEquals(13950.0, octSummary.total, 0.0)
        assertEquals(3950.0, octSummary.everyday, 0.0)
        assertEquals(10000.0, octSummary.cash, 0.0)
        assertEquals(0, octSummary.gaps)

        val reasons = monthTransactions(db, "2026-09").filter { it.txn.status == TxnStatus.EXCLUDED }.map { it.txn.reason }.sortedBy { it }
        assertEquals(listOf("card_payment", "duplicate_sms", "income", "otp"), reasons)
    }

    @Test
    fun everyRowOpensItsOriginalSmsWithHighlightedFields() {
        imp(backupXml(baseMessages()))
        for (month in listOf("2026-09", "2026-10")) {
            for (row in monthTransactions(db, month)) {
                assertTrue(row.body.isNotEmpty())
                val amountOrig = row.txn.amountOrig ?: continue
                val span = row.txn.matchSpans?.get(SpanField.AMOUNT) ?: throw AssertionError("no amount span for ${row.body}")
                assertEquals(amountOrig, row.body.substring(span.start, span.end).replace(",", "").toDouble(), 0.0)
                row.txn.matchSpans?.get(SpanField.MERCHANT)?.let { assertTrue(it.end > it.start) }
            }
        }
    }

    @Test
    fun changingAMerchantCategoryUpdatesAllItsTransactionsAndSurvivesRebuilds() {
        val msgs = baseMessages()
        msgs.add(Msg("NationsSMS", oct + 3 * DAY_MS, card("250.00", "SPAR GALLE", "90,000.00")))
        imp(backupXml(msgs))
        val before = monthSummaries(db, rules).single { it.month == "2026-10" }
        assertEquals(2, setMerchantCategory(db, "SPAR GALLE", "cash"))
        val after = monthSummaries(db, rules).single { it.month == "2026-10" }
        assertEquals(before.cash + 1000, after.cash, 0.0)
        assertEquals(before.everyday - 1000, after.everyday, 0.0)
        assertEquals(before.total, after.total, 0.0)
        rebuildAll(db, rules)
        val rows = db.query("SELECT category, category_source FROM txn WHERE merchant_key = 'SPAR GALLE'")
        assertEquals(listOf("cash" to "user", "cash" to "user"), rows.map { it.string("category") to it.string("category_source") })
        // Removing the correction goes back to the keyword category.
        clearMerchantCategory(db, "SPAR GALLE", rules)
        val reset = db.query("SELECT category, category_source FROM txn WHERE merchant_key = 'SPAR GALLE'")
        assertEquals(listOf("groceries" to "keyword", "groceries" to "keyword"), reset.map { it.string("category") to it.string("category_source") })
    }

    @Test
    fun vendorAssignmentsApplyToEveryMonthAndToFutureImports() {
        val msgs = baseMessages()
        // No keyword matches this vendor, so the app can only guess its category.
        msgs.add(Msg("NationsSMS", sep + 11 * DAY_MS, card("3,000.00", "MR LANKA TRADERS", "88,000.00")))
        msgs.add(Msg("NationsSMS", oct + 4 * DAY_MS, card("1,200.00", "MR LANKA TRADERS", "89,050.00")))
        imp(backupXml(msgs))

        val sepVendors = monthVendors(db, "2026-09")
        val traders = sepVendors.first()
        assertEquals("MR LANKA TRADERS", traders.merchantKey)
        assertTrue(traders.needsCategory)
        assertEquals("shopping_other", traders.category)
        assertEquals(CategorySource.FALLBACK, traders.source)
        assertEquals(1, traders.txnCount)
        assertEquals(3000.0, traders.total, 0.0)
        assertEquals(2, traders.allMonthsCount)
        // Keyword matches and refunds of them are not flagged; the refund nets the purchase out.
        val keells = sepVendors.single { it.merchantKey == "KEELLS SUPER" }
        assertFalse(keells.needsCategory)
        assertEquals("groceries", keells.category)
        assertEquals(2, keells.txnCount)
        assertEquals(0.0, keells.total, 0.0)
        assertEquals(listOf(1, 1), monthSummaries(db, rules).map { it.vendorsToCategorise })

        val octBefore = monthSummaries(db, rules).single { it.month == "2026-10" }
        assertEquals(2, setMerchantCategory(db, "MR LANKA TRADERS", "electronics"))

        for (month in listOf("2026-09", "2026-10")) {
            val v = monthVendors(db, month).single { it.merchantKey == "MR LANKA TRADERS" }
            assertEquals("electronics", v.category)
            assertEquals(CategorySource.USER, v.source)
            assertFalse(v.needsCategory)
        }
        assertEquals(listOf(0, 0), monthSummaries(db, rules).map { it.vendorsToCategorise })
        // Totals move between categories of the same group; the month total is unchanged.
        val octAfter = monthSummaries(db, rules).single { it.month == "2026-10" }
        assertEquals(octBefore.total, octAfter.total, 0.0)
        assertEquals(octBefore.everyday, octAfter.everyday, 0.0)

        // Upcoming months: a later backup with a new purchase from the same vendor uses the saved category.
        val nov = Msg("NationsSMS", utc(2026, 11, 3, 5), card("500.00", "MR LANKA TRADERS", "88,550.00"))
        val r = imp(backupXml(msgs + nov))
        assertEquals(1, r.newSms)
        val novVendor = monthVendors(db, "2026-11").single()
        assertEquals("electronics", novVendor.category)
        assertEquals(CategorySource.USER, novVendor.source)
        assertEquals(3, novVendor.allMonthsCount)
        assertEquals(0, monthSummaries(db, rules).single { it.month == "2026-11" }.vendorsToCategorise)
    }

    @Test
    fun allVendorsCoverEveryMonthWithGuessedOnesFirst() {
        val msgs = baseMessages()
        msgs.add(Msg("NationsSMS", sep + 11 * DAY_MS, card("3,000.00", "MR LANKA TRADERS", "88,000.00")))
        msgs.add(Msg("NationsSMS", oct + 4 * DAY_MS, card("1,200.00", "MR LANKA TRADERS", "89,050.00")))
        imp(backupXml(msgs))

        val all = allVendors(db)
        val traders = all.first()
        assertEquals("MR LANKA TRADERS", traders.merchantKey)
        assertTrue(traders.needsCategory)
        assertEquals(2, traders.txnCount) // September and October together
        assertEquals(4200.0, traders.total, 0.0)
        assertEquals(2, traders.allMonthsCount)
        // Vendors from both months are listed once each.
        assertTrue(all.any { it.merchantKey == "KEELLS SUPER" } && all.any { it.merchantKey == "SPAR GALLE" })
        assertEquals(all.size, all.map { it.merchantKey }.toSet().size)
        assertEquals(1, guessedVendorCount(db))
        // The month view still counts only its month.
        assertEquals(1, monthVendors(db, "2026-09").single { it.merchantKey == "MR LANKA TRADERS" }.txnCount)

        setMerchantCategory(db, "MR LANKA TRADERS", "electronics")
        assertEquals(0, guessedVendorCount(db))
        assertEquals(CategorySource.USER, allVendors(db).single { it.merchantKey == "MR LANKA TRADERS" }.source)
    }

    @Test
    fun clearsTheVerifiedFlagOnlyForMonthsALaterImportChanges() {
        imp(backupXml(baseMessages()))
        setMonthVerified(db, "2026-09", true, 111)
        setMonthVerified(db, "2026-10", true, 222)
        // Same file again: nothing changes.
        imp(backupXml(baseMessages()), ImportMode.FULL)
        assertEquals(111L, monthVerifiedAt(db, "2026-09"))
        // A new October message un-verifies October only.
        val extra = Msg("NationsSMS", oct + 5 * DAY_MS, card("10.00", "SPAR GALLE", "90,240.00"))
        val r = imp(backupXml(baseMessages() + extra))
        assertEquals(listOf("2026-10"), r.rebuild.unverifiedMonths)
        assertEquals(111L, monthVerifiedAt(db, "2026-09"))
        assertNull(monthVerifiedAt(db, "2026-10"))
        // Re-categorising does not un-verify.
        setMonthVerified(db, "2026-10", true, 333)
        setMerchantCategory(db, "SPAR GALLE", "fuel")
        rebuildAll(db, rules)
        assertEquals(333L, monthVerifiedAt(db, "2026-10"))
    }

    @Test
    fun rejectsAnInvalidRulesOverrideWithoutSavingIt() {
        val bad = mutatedRules { r ->
            val first = r.getValue("rules").jsonArray[0]
            r["rules"] = JsonArray(listOf(first))
            r.editAt("rules", 0) { it["patterns"] = JsonArray(listOf(JsonPrimitive("{AMT} (("))) }
        }
        try {
            saveRulesOverride(db, bad)
            fail("Expected RulesError")
        } catch (e: RulesError) {
            assertTrue(e.message!!, e.message!!.contains("invalid regular expression"))
        }
        assertNull(db.first("SELECT value FROM import_state WHERE key = ?", listOf("rules_override")))
    }

    @Test
    fun deleteAllDataKeepsSettingsButClearsTheWatermark() {
        imp(backupXml(baseMessages()))
        db.run("INSERT INTO import_state (key, value) VALUES ('folder_name', 'SMS')")
        deleteAllData(db, keepSettings = true)
        assertEquals(0, db.first("SELECT COUNT(*) AS n FROM sms")!!.int("n"))
        assertEquals(0, db.first("SELECT COUNT(*) AS n FROM txn")!!.int("n"))
        assertNull(db.first("SELECT value FROM import_state WHERE key = 'watermark_ms'"))
        assertEquals("SMS", db.first("SELECT value FROM import_state WHERE key = 'folder_name'")!!.string("value"))
    }
}

package com.kavvisha.smsexpensetracker.core

import com.kavvisha.smsexpensetracker.core.db.ImportMode
import com.kavvisha.smsexpensetracker.core.db.deleteSenderChoice
import com.kavvisha.smsexpensetracker.core.db.first
import com.kavvisha.smsexpensetracker.core.db.importBackup
import com.kavvisha.smsexpensetracker.core.db.loadRules
import com.kavvisha.smsexpensetracker.core.db.monthSummaries
import com.kavvisha.smsexpensetracker.core.db.monthTransactions
import com.kavvisha.smsexpensetracker.core.db.monthVendors
import com.kavvisha.smsexpensetracker.core.db.rebuildAll
import com.kavvisha.smsexpensetracker.core.db.saveSenderChoice
import com.kavvisha.smsexpensetracker.core.db.scanSenders
import com.kavvisha.smsexpensetracker.core.db.senderOverview
import com.kavvisha.smsexpensetracker.core.db.vendorTransactions
import com.kavvisha.smsexpensetracker.core.rules.SenderChoice
import com.kavvisha.smsexpensetracker.core.rules.bankForSender
import com.kavvisha.smsexpensetracker.core.rules.builtinRules
import com.kavvisha.smsexpensetracker.core.rules.withSenderChoices
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SendersTest {
    private lateinit var db: JdbcSqlDb
    private val sep = utc(2026, 9, 5, 5)
    private val oct = utc(2026, 10, 5, 5)

    @Before
    fun open() {
        db = JdbcSqlDb()
    }

    @After
    fun close() = db.close()

    private fun imp(msgs: List<Msg>, mode: ImportMode = ImportMode.FILE) =
        importBackup(db, loadRules(db).rules, bytesSource(backupXml(msgs).toByteArray()), mode)

    private fun messages() = listOf(
        Msg("NationsSMS", sep, card("1,000.00", "KEELLS SUPER", "100,000.00")),
        Msg("HNB", oct, sample("hnb_debit").body),
        Msg("NationsSMS", oct + DAY_MS, card("750.00", "SPAR GALLE", "99,250.00")),
        // A bank alert from a sender name the rules do not know yet.
        Msg("NTB Alerts", oct + 2 * DAY_MS, card("2,000.00", "SPAR GALLE", "97,250.00")),
        Msg("Amma", oct + 3 * DAY_MS, "Call me"),
        Msg("8822", oct + 3 * DAY_MS, "BAL", type = "2"),
    )

    @Test
    fun choicesTurnSendersOffAndAddNewOnes() {
        val base = builtinRules()
        val applied = base.withSenderChoices(
            listOf(SenderChoice("HNB", "hnb", enabled = false), SenderChoice("NTB Alerts", "ntb", enabled = true)),
        )
        assertNull(bankForSender(applied, "HNB"))
        assertEquals("ntb", bankForSender(applied, "ntbalerts")?.id)
        assertEquals("ntb", bankForSender(applied, "Nations SMS")?.id) // untouched built-in, any spacing
        assertEquals("hnb", bankForSender(base, "HNB")?.id) // the bundled rules are not modified
    }

    @Test
    fun aTurnedOffSenderIsSkippedAndHiddenUntilTurnedBackOn() {
        imp(messages())
        val octBefore = monthSummaries(db, loadRules(db).rules).single { it.month == "2026-10" }
        assertEquals(750.0 + 3200.0, octBefore.total, 0.0)

        saveSenderChoice(db, "HNB", "hnb", enabled = false)
        val rules = loadRules(db).rules
        val summary = rebuildAll(db, rules)
        assertEquals(2, summary.txnCount)
        assertFalse(monthTransactions(db, "2026-10").any { it.address == "HNB" })
        assertEquals(750.0, monthSummaries(db, rules).single { it.month == "2026-10" }.total, 0.0)

        // New messages from it are not stored either.
        val later = Msg("HNB", oct + 20 * DAY_MS, sample("hnb_generic_own").body)
        val r = imp(messages() + later, ImportMode.FULL)
        assertEquals(0, r.newSms)
        assertEquals(1, db.first("SELECT COUNT(*) AS n FROM sms WHERE address = 'HNB'")!!.int("n"))

        val hnb = senderOverview(db, rules).single { it.key == "hnb" }
        assertFalse(hnb.enabled)
        assertTrue(hnb.builtin)
        assertEquals(1, hnb.stored)

        // Back on: the stored message returns without a re-import.
        deleteSenderChoice(db, "HNB")
        val on = loadRules(db).rules
        rebuildAll(db, on)
        assertTrue(monthTransactions(db, "2026-10").any { it.address == "HNB" })
        assertTrue(senderOverview(db, on).single { it.key == "hnb" }.enabled)
    }

    @Test
    fun anAddedSenderIsReadWithItsBanksRules() {
        val first = imp(messages())
        assertEquals(3, first.bankSms) // 'NTB Alerts' is not a known sender yet
        assertEquals(0, db.first("SELECT COUNT(*) AS n FROM sms WHERE address = 'NTB Alerts'")!!.int("n"))

        saveSenderChoice(db, "NTB Alerts", "ntb", enabled = true)
        val r = imp(messages(), ImportMode.FULL)
        assertEquals(1, r.newSms)
        val row = monthTransactions(db, "2026-10").single { it.address == "NTB Alerts" }
        assertEquals("ntb_card_approved", row.txn.ruleId)
        assertEquals(TxnStatus.COUNTED, row.txn.status)
        assertEquals(2000.0, row.txn.amountLkr!!, 0.0)

        val added = senderOverview(db, loadRules(db).rules).single { it.key == "ntbalerts" }
        assertFalse(added.builtin)
        assertTrue(added.enabled)
        assertEquals("ntb", added.bank?.id)
        assertEquals(1, added.stored)
    }

    @Test
    fun scanningABackupListsReceivedSendersWithoutStoringAnything() {
        val seen = scanSenders(bytesSource(backupXml(messages()).toByteArray()))
        assertEquals(listOf("NationsSMS" to 2, "Amma" to 1, "HNB" to 1, "NTB Alerts" to 1), seen.map { it.address to it.messages })
        val nations = seen.first()
        assertEquals(oct + DAY_MS, nations.lastMs)
        assertTrue(nations.lastBody.contains("SPAR GALLE"))
        assertEquals(0, db.first("SELECT COUNT(*) AS n FROM sms")!!.int("n"))
    }

    @Test
    fun vendorSmsCanBeListedForOneMonthOrAll() {
        saveSenderChoice(db, "NTB Alerts", "ntb", enabled = true)
        imp(messages() + Msg("NationsSMS", sep + DAY_MS, card("500.00", "SPAR GALLE", "99,500.00")))
        val oct = vendorTransactions(db, "SPAR GALLE", "2026-10")
        assertEquals(2, oct.size)
        assertTrue(oct[0].txn.dateMs > oct[1].txn.dateMs) // newest first
        assertTrue(oct.all { it.body.contains("SPAR GALLE") })
        assertEquals(3, vendorTransactions(db, "SPAR GALLE").size)
        assertEquals(3, monthVendors(db, "2026-10").single { it.merchantKey == "SPAR GALLE" }.allMonthsCount)
    }
}

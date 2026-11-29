package com.kavvisha.smsexpensetracker.core

import com.kavvisha.smsexpensetracker.core.db.CategoryNameError
import com.kavvisha.smsexpensetracker.core.db.ImportMode
import com.kavvisha.smsexpensetracker.core.db.addUserCategory
import com.kavvisha.smsexpensetracker.core.db.deleteUserCategory
import com.kavvisha.smsexpensetracker.core.db.first
import com.kavvisha.smsexpensetracker.core.db.importBackup
import com.kavvisha.smsexpensetracker.core.db.loadRules
import com.kavvisha.smsexpensetracker.core.db.monthSummaries
import com.kavvisha.smsexpensetracker.core.db.monthTransactions
import com.kavvisha.smsexpensetracker.core.db.periodSummary
import com.kavvisha.smsexpensetracker.core.db.rebuildAll
import com.kavvisha.smsexpensetracker.core.db.rebuildIfRulesChanged
import com.kavvisha.smsexpensetracker.core.db.setMerchantCategory
import com.kavvisha.smsexpensetracker.core.db.updateUserCategory
import com.kavvisha.smsexpensetracker.core.db.userCategories
import com.kavvisha.smsexpensetracker.core.db.vendorsPerCategory
import com.kavvisha.smsexpensetracker.core.rules.builtinRules
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class CategoriesTest {
    private lateinit var db: JdbcSqlDb
    private val oct = utc(2026, 10, 5, 5)
    private val octRange = DateRange(dayStart(2026, 10, 1), dayStart(2026, 11, 1) - 1)

    /** A card purchase, a transfer, and a card settlement paid from the bank account. */
    private val messages = listOf(
        Msg("NationsSMS", oct, card("750.00", "SPAR GALLE", "99,250.00")),
        Msg("NationsSMS", oct + DAY_MS, "Other Bank Transfer (CEFTS) was performed on your Account No. $NTB_ACCT for LKR 15,000.00 DR"),
        Msg("NationsSMS", oct + 2 * DAY_MS, "CC Payment was performed on your Account No. $NTB_ACCT for LKR 40,000.00 DR"),
    )

    @Before
    fun open() {
        db = JdbcSqlDb()
        importBackup(db, loadRules(db).rules, bytesSource(backupXml(messages).toByteArray()), ImportMode.FILE)
    }

    @After
    fun close() = db.close()

    private fun rules() = loadRules(db).rules

    private fun categoryOf(merchant: String) =
        monthTransactions(db, "2026-10").single { it.txn.merchant == merchant }.txn.category

    @Test
    fun creditCardPaymentIsBuiltInAndNotCounted() {
        val def = builtinRules().categoryById.getValue("credit_card_payment")
        assertEquals("Credit card payment", def.name)
        assertEquals(CategoryGroup.NOT_SPENDING, def.group)
        assertFalse(def.group.counts)
        // Its keywords catch an obvious settlement that the classification rules let through.
        assertEquals("credit_card_payment", categoryOf("CC Payment"))
    }

    @Test
    fun notCountedSpendingStaysOutOfEveryTotal() {
        val oct = monthSummaries(db, rules()).single()
        assertEquals(750.0 + 15000.0, oct.total, 0.0) // not the 40,000 settlement
        assertEquals(2, oct.txnCount)
        assertEquals(40000.0, oct.notCounted, 0.0)
        assertEquals(1, oct.notCountedCount)

        val p = periodSummary(db, rules(), octRange)
        assertEquals(oct.total, p.total, 0.0)
        assertEquals(p.total, p.everyday + p.cash + p.loans + p.transfers, 0.005)
        assertEquals(40000.0, p.notCounted, 0.0)
        assertEquals(oct.total, p.byMonth.sumOf { it.total }, 0.0)
        // Listed last, flagged, and not part of the counted categories' sum.
        val last = p.byCategory.last()
        assertEquals("credit_card_payment", last.category)
        assertFalse(last.counted)
        assertEquals(p.total, p.byCategory.filter { it.counted }.sumOf { it.total }, 0.005)
    }

    @Test
    fun assigningAVendorToCreditCardPaymentRemovesItFromTotals() {
        val before = monthSummaries(db, rules()).single()
        val transfer = monthTransactions(db, "2026-10").single { it.txn.merchant!!.startsWith("Other Bank") }.txn.merchantKey!!
        setMerchantCategory(db, transfer, "credit_card_payment")
        val after = monthSummaries(db, rules()).single()
        assertEquals(before.total - 15000.0, after.total, 0.0)
        assertEquals(before.transfers - 15000.0, after.transfers, 0.0)
        assertEquals(before.notCounted + 15000.0, after.notCounted, 0.0)
        // The choice survives a rebuild, like any correction.
        rebuildAll(db, rules())
        assertEquals(after.total, monthSummaries(db, rules()).single().total, 0.0)
    }

    @Test
    fun userCategoriesCanBeAddedUsedRenamedAndDeleted() {
        val id = addUserCategory(db, rules(), "  Kids'   school ", CategoryGroup.EVERYDAY, now = 1_000)
        assertTrue(id.startsWith("u_"))
        val cat = userCategories(db).single()
        assertEquals("Kids' school", cat.name) // spaces tidied
        assertEquals("Kids' school", rules().categoryById.getValue(id).name)
        assertTrue(rules().categories.any { it.def.id == id && it.keywords.isEmpty() }) // never picked automatically

        // Names must be unique, including against built-in categories.
        for (bad in listOf("kids' SCHOOL", "Groceries & supermarkets", "   ")) {
            try {
                addUserCategory(db, rules(), bad, CategoryGroup.EVERYDAY)
                fail("Expected '$bad' to be rejected")
            } catch (_: CategoryNameError) {
            }
        }

        // Assign a vendor; the category's group decides which total it lands in.
        setMerchantCategory(db, "SPAR GALLE", id)
        assertEquals(id, categoryOf("SPAR GALLE"))
        assertEquals(1, vendorsPerCategory(db)[id])
        val everyday = monthSummaries(db, rules()).single().everyday
        updateUserCategory(db, rules(), id, "School fees", CategoryGroup.NOT_SPENDING)
        assertEquals("School fees", rules().categoryById.getValue(id).name)
        val moved = monthSummaries(db, rules()).single()
        assertEquals(everyday - 750.0, moved.everyday, 0.0)
        assertEquals(40000.0 + 750.0, moved.notCounted, 0.0)

        // Deleting sends its vendors back to automatic categories.
        deleteUserCategory(db, id)
        rebuildAll(db, rules())
        assertTrue(userCategories(db).isEmpty())
        assertEquals("groceries", categoryOf("SPAR GALLE"))
        assertEquals(null, vendorsPerCategory(db)[id])
    }

    @Test
    fun storedTransactionsAreRebuiltOnceWhenTheRulesChange() {
        val loaded = loadRules(db)
        // Pretend the data was derived with older rules: an old category on the settlement.
        db.run("UPDATE txn SET category = 'transfers_out' WHERE merchant = 'CC Payment'")
        assertTrue(rebuildIfRulesChanged(db, loaded))
        assertEquals("credit_card_payment", categoryOf("CC Payment"))
        assertFalse(rebuildIfRulesChanged(db, loaded))
        assertEquals(loaded.sourceKey, db.first("SELECT value FROM import_state WHERE key = 'rules_key'")!!.string("value"))
    }
}

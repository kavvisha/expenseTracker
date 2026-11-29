package com.kavvisha.smsexpensetracker.core

import com.kavvisha.smsexpensetracker.core.rules.Classification
import com.kavvisha.smsexpensetracker.core.rules.CategoryDecision
import com.kavvisha.smsexpensetracker.core.rules.ParsedSms
import com.kavvisha.smsexpensetracker.core.rules.RulesError
import com.kavvisha.smsexpensetracker.core.rules.builtinRules
import com.kavvisha.smsexpensetracker.core.rules.builtinRulesJson
import com.kavvisha.smsexpensetracker.core.rules.classify
import com.kavvisha.smsexpensetracker.core.rules.compileRules
import com.kavvisha.smsexpensetracker.core.rules.decideCategory
import com.kavvisha.smsexpensetracker.core.rules.normaliseBody
import com.kavvisha.smsexpensetracker.core.rules.parseSms
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Edits a copy of the bundled rules JSON, e.g. to break one pattern. */
fun mutatedRules(edit: (MutableMap<String, JsonElement>) -> Unit): String {
    val root = Json.parseToJsonElement(builtinRulesJson).jsonObject.toMutableMap()
    edit(root)
    return JsonObject(root).toString()
}

/** Replaces element [index] of array [key] with [transform] applied to it. */
fun MutableMap<String, JsonElement>.editAt(key: String, index: Int, transform: (MutableMap<String, JsonElement>) -> Unit) {
    val list = getValue(key).jsonArray.toMutableList()
    val item = list[index].jsonObject.toMutableMap()
    transform(item)
    list[index] = JsonObject(item)
    this[key] = JsonArray(list)
}

class RulesTest {
    private val rules = builtinRules()

    private fun parse(name: String): ParsedSms {
        val s = sample(name)
        return parseSms(rules, s.sender, s.body)
    }

    private fun txn(name: String): ParsedSms.Txn =
        parse(name) as? ParsedSms.Txn ?: throw AssertionError("$name did not parse as a transaction (got ${parse(name)::class.simpleName})")

    private fun highlighted(name: String, field: String): String? {
        val span = parse(name).spans[field] ?: return null
        return sample(name).body.substring(span.start, span.end)
    }

    private fun classifyOf(name: String): Classification {
        val p = txn(name)
        return classify(rules, p.rule.def.id, p.fields.direction, p.fields.accountKind, p.fields.merchantRaw, sample(name).body)
    }

    private fun categoryOf(name: String): String {
        val p = txn(name)
        val c = classifyOf(name)
        return decideCategory(
            rules, p.rule, p.fields.merchant, p.fields.merchant?.uppercase(), p.fields.currency, c.category, null, emptyMap(),
        ).category
    }

    private fun expectRulesError(json: String, contains: String? = null) {
        try {
            compileRules(json)
            fail("Expected RulesError")
        } catch (e: RulesError) {
            if (contains != null) assertTrue("'${e.message}' should mention '$contains'", e.message!!.contains(contains))
        }
    }

    // --- built-in rules file ---

    @Test
    fun builtinRulesCompile() {
        compileRules(builtinRulesJson)
    }

    @Test
    fun rejectsBrokenOverridesWithReadableErrors() {
        expectRulesError(mutatedRules { r -> r.editAt("rules", 0) { it["patterns"] = JsonArray(listOf(JsonPrimitive("Transaction Approved (unclosed"))) } })
        expectRulesError(
            mutatedRules { r -> r.editAt("rules", 0) { it["patterns"] = JsonArray(listOf(JsonPrimitive("Transaction Approved"))) } },
            "amount group",
        )
        expectRulesError(
            mutatedRules { r -> r.editAt("classification", 0) { it["category"] = JsonPrimitive("nope") } },
            "unknown category",
        )
        expectRulesError("{ not json", "Not valid JSON")
    }

    // --- normaliseBody ---

    @Test
    fun normaliseBodyCollapsesWhitespaceAndMapsOffsets() {
        val n = normaliseBody("  a \n\n b  c ")
        assertEquals("a b c", n.text)
        assertEquals(listOf(2, 3, 7, 8, 10), n.map.toList())
    }

    // --- ntb_card_approved ---

    @Test
    fun cardApprovedExtractsAmountMerchantBalanceAndCard() {
        val p = txn("ntb_card_approved")
        assertEquals("ntb_card_approved", p.rule.def.id)
        with(p.fields) {
            assertEquals(750.0, amount, 0.0)
            assertEquals("LKR", currency)
            assertEquals("SPAR GALLE", merchant)
            assertEquals(1380443.96, balance!!, 0.0)
            assertEquals(Direction.OUT, direction)
            assertEquals("Amex 9001", account)
            assertEquals("ntb:card:9001", accountKey)
        }
        assertEquals("750.00", highlighted("ntb_card_approved", "amount"))
        assertEquals("SPAR GALLE", highlighted("ntb_card_approved", "merchant"))
        assertEquals("1380443.96", highlighted("ntb_card_approved", "balance"))
        assertEquals(TxnStatus.COUNTED, classifyOf("ntb_card_approved").status)
        assertEquals("groceries", categoryOf("ntb_card_approved"))
    }

    @Test
    fun cardApprovedHandlesForeignCurrency() {
        val f = txn("ntb_card_approved_usd").fields
        assertEquals(20.0, f.amount, 0.0)
        assertEquals("USD", f.currency)
        assertEquals("ANTHROPIC SAN FRANCISCO", f.merchant)
        assertEquals("software", categoryOf("ntb_card_approved_usd"))
    }

    @Test
    fun cardApprovedHandlesNewlinesAndSeparatorsWithOriginalOffsets() {
        val f = txn("ntb_card_approved_multiline").fields
        assertEquals(1250.5, f.amount, 0.0)
        assertEquals("UBER EATS", f.merchant)
        assertEquals(1373193.46, f.balance!!, 0.0)
        assertEquals("UBER EATS", highlighted("ntb_card_approved_multiline", "merchant"))
        assertEquals("1,373,193.46", highlighted("ntb_card_approved_multiline", "balance"))
        assertEquals("restaurants", categoryOf("ntb_card_approved_multiline"))
    }

    @Test
    fun cashAdvancesToSavingsAreExcluded() {
        val c = classifyOf("ntb_card_cash_advance")
        assertEquals(TxnStatus.EXCLUDED, c.status)
        assertEquals("cash_advance", c.reason)
    }

    // --- ntb_card_reversal ---

    @Test
    fun cardReversalIsARefundThatIncreasesTheBalance() {
        val p = txn("ntb_card_reversal")
        assertEquals("ntb_card_reversal", p.rule.def.id)
        assertEquals(750.0, p.fields.amount, 0.0)
        assertEquals(Direction.IN, p.fields.direction)
        assertEquals("SPAR GALLE", p.fields.merchant)
        assertEquals(1381193.96, p.fields.balance!!, 0.0)
        val c = classifyOf("ntb_card_reversal")
        assertEquals(TxnStatus.REFUND, c.status)
        assertEquals("card_reversal", c.reason)
    }

    // --- ntb_debit_pos ---

    @Test
    fun debitPosParsesADebitCardPurchase() {
        val f = txn("ntb_debit_pos").fields
        assertEquals(2450.0, f.amount, 0.0)
        assertEquals("KEELLS SUPER NAWALA", f.merchant)
        assertEquals(85320.5, f.balance!!, 0.0)
        assertEquals(Direction.OUT, f.direction)
        assertEquals("NTB 9002", f.account)
        assertEquals("KEELLS SUPER NAWALA", highlighted("ntb_debit_pos", "merchant"))
        assertEquals("groceries", categoryOf("ntb_debit_pos"))
    }

    @Test
    fun posReversalIsARefundWithThePrefixStripped() {
        val f = txn("ntb_debit_pos_reversal").fields
        assertEquals(Direction.IN, f.direction)
        assertEquals("KEELLS SUPER NAWALA", f.merchant)
        val c = classifyOf("ntb_debit_pos_reversal")
        assertEquals(TxnStatus.REFUND, c.status)
        assertEquals("reversal", c.reason)
    }

    // --- ntb_account ---

    @Test
    fun accountDrIsOutCrIsIn() {
        val f = txn("ntb_account_cefts").fields
        assertEquals(15000.0, f.amount, 0.0)
        assertEquals(Direction.OUT, f.direction)
        assertEquals("Other Bank Transfer (CEFTS)", f.merchant)
        assertEquals("NTB 9002", f.account)
        assertNull(f.balance)
        assertEquals(Direction.IN, txn("ntb_account_salary").fields.direction)
    }

    @Test
    fun accountEntriesAreClassifiedAndCategorised() {
        assertEquals("transfers_out", categoryOf("ntb_account_cefts"))
        assertEquals("loans", categoryOf("ntb_account_loan"))
        assertEquals("cash", categoryOf("ntb_account_atm"))
        fun check(name: String, status: TxnStatus, reason: String, category: String? = null) {
            val c = classifyOf(name)
            assertEquals(name, status, c.status)
            assertEquals(name, reason, c.reason)
            if (category != null) assertEquals(name, category, c.category)
        }
        check("ntb_account_salary", TxnStatus.EXCLUDED, "income")
        check("ntb_account_card_payment", TxnStatus.EXCLUDED, "card_payment")
        check("ntb_account_own_transfer", TxnStatus.EXCLUDED, "own_transfer")
        check("ntb_account_cash_advance_cr", TxnStatus.EXCLUDED, "cash_advance")
        check("ntb_account_atm_charge_cr", TxnStatus.REFUND, "fee_reversal", "bank_fees")
        check("ntb_account_cefts_reversal", TxnStatus.REFUND, "reversal")
    }

    // --- ntb_card_payment ---

    @Test
    fun cardPaymentIsAnExcludedPaymentIntoTheCard() {
        val f = txn("ntb_card_payment").fields
        assertEquals(100000.0, f.amount, 0.0)
        assertEquals(Direction.IN, f.direction)
        assertEquals("ntb:card:9001", f.accountKey)
        val c = classifyOf("ntb_card_payment")
        assertEquals(TxnStatus.EXCLUDED, c.status)
        assertEquals("card_payment", c.reason)
    }

    // --- ntb_transfer_confirm ---

    @Test
    fun transferConfirmParsesBothWordings() {
        val funds = txn("ntb_transfer_confirm_funds").fields
        assertEquals(15000.0, funds.amount, 0.0)
        assertEquals("Fund transfer", funds.merchant)
        val bill = txn("ntb_transfer_confirm_bill")
        assertEquals("ntb_transfer_confirm", bill.rule.def.id)
        assertEquals(2500.0, bill.fields.amount, 0.0)
        assertEquals("DIALOG AXIATA", bill.fields.merchant)
        assertEquals("utilities", categoryOf("ntb_transfer_confirm_bill"))
    }

    // --- sampath_account ---

    @Test
    fun sampathPosDebitsWithOptionalTimestamp() {
        val f = txn("sampath_pos").fields
        assertEquals(1500.0, f.amount, 0.0)
        assertEquals(Direction.OUT, f.direction)
        assertEquals("POS/KEELLS SUPER KIRIBATHGODA", f.merchant)
        assertEquals("Sampath 9003", f.account)
        assertEquals("groceries", categoryOf("sampath_pos"))
    }

    @Test
    fun sampathFreeTextRemarksAreTransfersOut() {
        assertEquals("TFR Vishwa", txn("sampath_tfr").fields.merchant)
        assertEquals("transfers_out", categoryOf("sampath_tfr"))
    }

    @Test
    fun sampathPosRevIsRefundAndCardPaymentIsExcluded() {
        val f = txn("sampath_pos_rev").fields
        assertEquals(Direction.IN, f.direction)
        assertEquals("POS/REV KEELLS SUPER", f.merchant)
        assertEquals(TxnStatus.REFUND, classifyOf("sampath_pos_rev").status)
        val c = classifyOf("sampath_card_payment")
        assertEquals(TxnStatus.EXCLUDED, c.status)
        assertEquals("card_payment", c.reason)
    }

    // --- hnb ---

    @Test
    fun hnbDebitParsesRemarksAndBalance() {
        val p = txn("hnb_debit")
        assertEquals("hnb_debit", p.rule.def.id)
        with(p.fields) {
            assertEquals(3200.0, amount, 0.0)
            assertEquals("CEB BILL PAYMENT", merchant)
            assertEquals(45210.0, balance!!, 0.0)
            assertEquals("HNB 9004", account)
            assertEquals(Direction.OUT, direction)
        }
        assertEquals("utilities", categoryOf("hnb_debit"))
    }

    @Test
    fun hnbGenericOwnTransferIsExcluded() {
        val p = txn("hnb_generic_own")
        assertEquals("hnb_generic", p.rule.def.id)
        assertEquals(10000.0, p.fields.amount, 0.0)
        assertEquals(35210.0, p.fields.balance!!, 0.0)
        assertEquals(Direction.OUT, p.fields.direction)
        val c = classifyOf("hnb_generic_own")
        assertEquals(TxnStatus.EXCLUDED, c.status)
        assertEquals("own_transfer", c.reason)
    }

    @Test
    fun hnbGenericCreditIsIncome() {
        val f = txn("hnb_generic_credit").fields
        assertEquals(Direction.IN, f.direction)
        assertEquals("INTEREST", f.merchant)
        val c = classifyOf("hnb_generic_credit")
        assertEquals(TxnStatus.EXCLUDED, c.status)
        assertEquals("income", c.reason)
    }

    // --- non-transactions ---

    @Test
    fun nonTransactionsAreIgnoredWithTheirReason() {
        for ((name, reason) in listOf(
            "ignore_otp" to "otp",
            "ignore_declined" to "declined",
            "ignore_promo" to "promo",
            "ignore_loyalty" to "loyalty",
        )) {
            val p = parse(name)
            assertTrue("$name should be ignored", p is ParsedSms.Ignored)
            assertEquals(name, reason, (p as ParsedSms.Ignored).ignore.def.reason)
            assertTrue("$name should highlight the match", p.spans.containsKey(SpanField.MATCH))
        }
    }

    @Test
    fun unknownBankWordingIsUnrecognised() {
        val p = parse("unrecognised")
        assertTrue(p is ParsedSms.Unrecognised)
        assertEquals("ntb", p.bank?.id)
    }

    @Test
    fun messagesFromOtherSendersHaveNoBank() {
        assertNull(parseSms(rules, "Mom", "LKR 500.00 debited from AC **1234 To Inq").bank)
    }

    // --- user mappings ---

    @Test
    fun userMappingsTakePriorityOverKeywords() {
        val p = txn("ntb_card_approved")
        val decision = decideCategory(
            rules, p.rule, "SPAR GALLE", "SPAR GALLE", "LKR", null, null, mapOf("SPAR GALLE" to "restaurants"),
        )
        assertEquals(CategoryDecision("restaurants", CategorySource.USER), decision)
    }

    // --- highlights ---

    @Test
    fun everySampleHighlightsTheFieldsItExtracted() {
        for ((name, s) in samples) {
            val p = parseSms(rules, s.sender, s.body) as? ParsedSms.Txn ?: continue
            val amount = p.spans[SpanField.AMOUNT] ?: throw AssertionError("$name has no amount span")
            assertEquals(name, p.fields.amount, parseAmount(s.body.substring(amount.start, amount.end))!!, 0.0)
            p.spans[SpanField.MERCHANT]?.let { assertEquals(name, p.fields.merchantRaw, s.body.substring(it.start, it.end).replace(Regex("\\s+"), " ").trim()) }
        }
    }
}

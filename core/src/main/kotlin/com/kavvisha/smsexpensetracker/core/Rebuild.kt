package com.kavvisha.smsexpensetracker.core

import com.kavvisha.smsexpensetracker.core.rules.CompiledRule
import com.kavvisha.smsexpensetracker.core.rules.CompiledRules
import com.kavvisha.smsexpensetracker.core.rules.KeywordHit
import com.kavvisha.smsexpensetracker.core.rules.ParsedSms
import com.kavvisha.smsexpensetracker.core.rules.ParsedTxnFields
import com.kavvisha.smsexpensetracker.core.rules.bankForSender
import com.kavvisha.smsexpensetracker.core.rules.classify
import com.kavvisha.smsexpensetracker.core.rules.decideCategory
import com.kavvisha.smsexpensetracker.core.rules.merchantKeyOf
import com.kavvisha.smsexpensetracker.core.rules.parseSms
import kotlin.math.abs

class RebuildOutput(
    val txns: List<TxnRecord>,
    val gaps: List<BalanceGapRecord>,
    /** month → hash of everything an import can change in that month. */
    val monthFingerprints: Map<String, String>,
)

/** Reasons that mean "this SMS repeats another one": never part of balances. */
val DUPLICATE_REASONS = setOf("duplicate_sms", "duplicate_confirmation")

private class Work(
    val index: Int,
    val sms: SmsRecord,
    val parsed: ParsedSms,
    val txn: TxnRecord,
) {
    val rule: CompiledRule? = (parsed as? ParsedSms.Txn)?.rule
    val fields: ParsedTxnFields? = (parsed as? ParsedSms.Txn)?.fields

    /** Status already decided (duplicate / confirmation). */
    var settled = false
    var forcedCategory: String? = null

    val isTxn get() = parsed is ParsedSms.Txn

    // Only valid for transaction items.
    val r: CompiledRule get() = rule!!
    val f: ParsedTxnFields get() = fields!!
}

private fun median(values: List<Double>): Double? {
    if (values.isEmpty()) return null
    val s = values.sorted()
    val mid = s.size / 2
    return if (s.size % 2 == 1) s[mid] else (s[mid - 1] + s[mid]) / 2
}

private fun round4(n: Double): Double = Math.round(n * 10000) / 10000.0

private fun initialRecord(sms: SmsRecord, parsed: ParsedSms, id: Long): TxnRecord {
    val base = TxnRecord(
        id = id,
        smsId = sms.id,
        bank = parsed.bank?.id,
        dateMs = sms.dateMs,
        month = monthOf(sms.dateMs),
        matchSpans = parsed.spans.ifEmpty { null },
    )
    when (parsed) {
        is ParsedSms.Ignored -> {
            base.ruleId = parsed.ignore.def.id
            base.status = TxnStatus.EXCLUDED
            base.reason = parsed.ignore.def.reason
        }
        is ParsedSms.Txn -> {
            val f = parsed.fields
            base.ruleId = parsed.rule.def.id
            base.accountKey = f.accountKey
            base.account = f.account
            base.merchant = f.merchant
            base.merchantKey = merchantKeyOf(f.merchant)
            base.currency = f.currency
            base.amountOrig = f.amount
            base.balanceAfter = f.balance
            base.direction = f.direction
        }
        is ParsedSms.Unrecognised -> Unit
    }
    return base
}

/**
 * Derives every transaction from the stored SMS. Deterministic: the same
 * messages, rules and user mappings always produce the same rows, so it is
 * safe to re-run after every import.
 */
fun rebuild(sms: List<SmsRecord>, rules: CompiledRules, userMap: Map<String, String>): RebuildOutput {
    // Messages from senders the user turned off stay stored but are left out, so turning them back on restores them.
    val sorted = sms.filter { bankForSender(rules, it.address) != null }
        .sortedWith(compareBy<SmsRecord> { it.dateMs }.thenBy { it.id })
    val items = sorted.mapIndexed { index, s ->
        val parsed = parseSms(rules, s.address, s.body)
        Work(index, s, parsed, initialRecord(s, parsed, index + 1L))
    }
    val txnItems = items.filter { it.isTxn }

    resolveUnknownAccounts(txnItems)
    markDuplicateResends(txnItems, rules.source.duplicateWindowMinutes * MINUTE_MS)
    matchConfirmations(txnItems)

    for (w in txnItems) {
        if (w.settled) continue
        val c = classify(rules, w.r.def.id, w.f.direction, w.f.accountKind, w.f.merchantRaw, w.sms.body)
        w.txn.status = c.status
        w.txn.reason = c.reason
        w.forcedCategory = c.category
    }

    val chains = accountChains(txnItems)
    convertCurrencies(rules, txnItems, chains)
    for (w in txnItems) {
        val amount = w.txn.amountLkr
        if (w.txn.status == TxnStatus.REFUND && amount != null) w.txn.amountLkr = -abs(amount)
    }
    categorise(rules, items, userMap)
    val gaps = checkBalances(chains)

    val txns = items.map { it.txn }
    return RebuildOutput(txns, gaps, fingerprints(txns))
}

/** Card payments etc. sometimes omit the card number: use the bank's only card if there is one. */
private fun resolveUnknownAccounts(items: List<Work>) {
    val known = LinkedHashMap<String, LinkedHashMap<String, String>>() // bank:kind → key → label
    for (w in items) {
        if (w.f.accountLast4 == null) continue
        val keys = known.getOrPut("${w.parsed.bank!!.id}:${w.f.accountKind.id}") { LinkedHashMap() }
        val prev = keys[w.f.accountKey]
        // Prefer a label that names the card brand over a generic one.
        if (prev == null || (prev.contains(" card ") && !w.f.account.contains(" card "))) {
            keys[w.f.accountKey] = w.f.account
        }
    }
    for (w in items) {
        val keys = known["${w.parsed.bank!!.id}:${w.f.accountKind.id}"]
        if (w.f.accountLast4 != null) {
            w.txn.account = keys?.get(w.f.accountKey) ?: w.txn.account
        } else if (keys != null && keys.size == 1) {
            val (key, label) = keys.entries.first()
            w.txn.accountKey = key
            w.txn.account = label
        }
    }
}

/** Banks sometimes resend the identical text within minutes: keep the first. */
private fun markDuplicateResends(items: List<Work>, windowMs: Long) {
    val first = HashMap<String, Work>()
    for (w in items) {
        val key = "${w.parsed.bank!!.id}\u0000${w.sms.body.trim()}"
        val prev = first[key]
        if (prev != null && w.sms.dateMs - prev.sms.dateMs <= windowMs) {
            w.settled = true
            w.txn.status = TxnStatus.EXCLUDED
            w.txn.reason = "duplicate_sms"
            w.txn.linkedSmsId = prev.sms.id
        } else {
            first[key] = w
        }
    }
}

/** "Funds transferred" style alerts usually repeat an account debit; keep only one. */
private fun matchConfirmations(items: List<Work>) {
    val consumed = HashSet<Work>()
    for (i in items.indices) {
        val w = items[i]
        val conf = w.r.def.confirmationOf
        if (conf == null || w.settled) continue
        val windowMs = conf.windowMinutes * MINUTE_MS
        var best: Work? = null
        fun consider(c: Work) {
            if (c.settled || c in consumed || c.r.def.id !in conf.rules) return
            if (c.f.direction != Direction.OUT || c.f.currency != w.f.currency) return
            if (toCents(c.f.amount) != toCents(w.f.amount)) return
            val b = best
            if (b == null || abs(c.sms.dateMs - w.sms.dateMs) < abs(b.sms.dateMs - w.sms.dateMs)) best = c
        }
        var j = i - 1
        while (j >= 0 && w.sms.dateMs - items[j].sms.dateMs <= windowMs) consider(items[j--])
        j = i + 1
        while (j < items.size && items[j].sms.dateMs - w.sms.dateMs <= windowMs) consider(items[j++])
        val match = best ?: continue
        consumed.add(match)
        w.settled = true
        w.txn.status = TxnStatus.EXCLUDED
        w.txn.reason = "duplicate_confirmation"
        w.txn.linkedSmsId = match.sms.id
        // The confirmation often names the payee the debit leaves out ("Bill Payment" → DIALOG).
        val payee = if (w.f.merchantRaw != null) w.f.merchant else null
        val debitMerchant = match.txn.merchant
        if (payee != null && debitMerchant != null && !debitMerchant.uppercase().contains(payee.uppercase())) {
            match.txn.merchant = "$debitMerchant · $payee"
            match.txn.merchantKey = merchantKeyOf(match.txn.merchant)
        }
    }
}

/** Per-account, time-ordered messages that move a balance. Unknown accounts are skipped. */
private fun accountChains(items: List<Work>): LinkedHashMap<String, MutableList<Work>> {
    val chains = LinkedHashMap<String, MutableList<Work>>()
    for (w in items) {
        if ((w.txn.reason ?: "") in DUPLICATE_REASONS) continue
        val key = w.txn.accountKey
        if (key == null || key.endsWith(":?")) continue
        chains.getOrPut(key) { mutableListOf() }.add(w)
    }
    return chains
}

/**
 * Foreign card alerts: LKR = drop in Available Bal since the previous alert on
 * the same card, if the implied rate is plausible. Otherwise the median of
 * those implied rates for the currency and month (marked estimated).
 */
private fun convertCurrencies(rules: CompiledRules, items: List<Work>, chains: Map<String, List<Work>>) {
    val plausible = rules.source.fx.plausibleRates
    val rates = LinkedHashMap<String, LinkedHashMap<String, MutableList<Double>>>() // currency → month → rates

    for (w in items) {
        if (w.f.currency == "LKR") {
            w.txn.amountLkr = w.f.amount
            w.txn.fxMethod = FxMethod.NONE
        }
    }
    for (chain in chains.values) {
        for (i in 1 until chain.size) {
            val w = chain[i]
            val prev = chain[i - 1]
            val cur = w.f.currency
            val balance = w.f.balance
            val prevBalance = prev.f.balance
            if (cur == "LKR" || balance == null || prevBalance == null) continue
            val delta = if (w.f.direction == Direction.OUT) prevBalance - balance else balance - prevBalance
            val rate = delta / w.f.amount
            val range = plausible[cur] ?: continue
            if (!(rate >= range.start && rate <= range.endInclusive)) continue
            w.txn.amountLkr = round2(delta)
            w.txn.fxMethod = FxMethod.BALANCE_DELTA
            w.txn.fxRate = round4(rate)
            rates.getOrPut(cur) { LinkedHashMap() }.getOrPut(w.txn.month) { mutableListOf() }.add(rate)
        }
    }

    val medianCache = HashMap<String, Double?>()
    fun estimateRate(cur: String, month: String): Double? {
        val cacheKey = "$cur|$month"
        if (medianCache.containsKey(cacheKey)) return medianCache[cacheKey]
        val byMonth = rates[cur]
        var rate = byMonth?.get(month)?.let { median(it) }
        if (rate == null && !byMonth.isNullOrEmpty()) {
            // Nearest month that has implied rates (ties → the earlier month).
            val nearest = byMonth.keys.sortedWith(
                compareBy<String> { abs(monthDistance(month, it)) }.thenBy { it },
            ).first()
            rate = median(byMonth.getValue(nearest))
        }
        if (rate == null) rate = rules.source.fx.defaultRates[cur]
        medianCache[cacheKey] = rate
        return rate
    }

    val bySms = items.associateBy { it.sms.id }
    for (w in items) {
        if (w.txn.fxMethod != null) continue
        val linked = w.txn.linkedSmsId
        val original = if ((w.txn.reason ?: "") in DUPLICATE_REASONS && linked != null) bySms[linked] else null
        if (original != null && original.txn.fxMethod == FxMethod.BALANCE_DELTA) {
            w.txn.amountLkr = original.txn.amountLkr
            w.txn.fxMethod = original.txn.fxMethod
            w.txn.fxRate = original.txn.fxRate
            continue
        }
        val rate = estimateRate(w.f.currency, w.txn.month)
        w.txn.fxMethod = FxMethod.ESTIMATED
        w.txn.fxRate = rate?.let { round4(it) }
        w.txn.amountLkr = rate?.let { round2(w.f.amount * it) }
    }
}

private fun categorise(rules: CompiledRules, items: List<Work>, userMap: Map<String, String>) {
    val keywordCache = HashMap<String, KeywordHit?>()
    val lookbackMs = rules.source.refundLookbackDays * DAY_MS
    val usedOriginals = HashSet<Work>()

    for (w in items) {
        if (!w.isTxn) continue
        val t = w.txn
        if (t.status != TxnStatus.COUNTED && t.status != TxnStatus.REFUND) continue

        var original: Work? = null
        if (t.status == TxnStatus.REFUND) {
            var anyMatch: Work? = null
            for (j in w.index - 1 downTo 0) {
                val c = items[j]
                if (t.dateMs - c.txn.dateMs > lookbackMs) break
                val o = c.txn
                if (o.status != TxnStatus.COUNTED || c in usedOriginals || o.accountKey != t.accountKey) continue
                val origAmount = o.amountOrig ?: continue
                if (o.currency != t.currency || toCents(origAmount) != toCents(t.amountOrig ?: 0.0)) continue
                if (o.merchantKey != null && o.merchantKey == t.merchantKey) {
                    original = c
                    break
                }
                if (anyMatch == null) anyMatch = c
            }
            if (original == null) original = anyMatch
            if (original != null) {
                usedOriginals.add(original)
                t.linkedSmsId = original.sms.id
            }
        }

        val decision = decideCategory(
            rules = rules,
            rule = w.r,
            merchant = t.merchant,
            merchantKey = t.merchantKey,
            currency = t.currency ?: "LKR",
            forced = w.forcedCategory,
            originalCategory = original?.txn?.category,
            userMap = userMap,
            keywordCache = keywordCache,
        )
        t.category = decision.category
        t.categorySource = decision.source
    }
}

/**
 * Between consecutive alerts that carry a balance, previous balance ± the
 * amounts in between must equal the new balance (tolerance 0.01).
 */
private fun checkBalances(chains: Map<String, List<Work>>): List<BalanceGapRecord> {
    val gaps = mutableListOf<BalanceGapRecord>()
    for ((accountKey, chain) in chains) {
        var anchor: Work? = null
        var expected = 0L // cents
        var verifiable = true
        for (w in chain) {
            if (anchor != null) {
                val amount = w.txn.amountLkr
                if (amount == null || w.txn.fxMethod == FxMethod.ESTIMATED) {
                    verifiable = false
                } else {
                    expected += (if (w.f.direction == Direction.IN) 1 else -1) * toCents(abs(amount))
                }
            }
            val balance = w.f.balance ?: continue
            val actual = toCents(balance)
            if (anchor != null && verifiable && abs(actual - expected) > 1) {
                gaps.add(
                    BalanceGapRecord(
                        accountKey = accountKey,
                        account = w.txn.account ?: accountKey,
                        month = w.txn.month,
                        fromTxn = anchor.txn.id,
                        toTxn = w.txn.id,
                        fromDateMs = anchor.txn.dateMs,
                        toDateMs = w.txn.dateMs,
                        expectedBalance = expected / 100.0,
                        actualBalance = actual / 100.0,
                        gapLkr = (actual - expected) / 100.0,
                    ),
                )
            }
            anchor = w
            expected = actual
            verifiable = true
        }
    }
    return gaps.sortedBy { it.toDateMs }
}

/** Category is left out on purpose: user re-categorising must not un-verify a month. */
private fun fingerprints(txns: List<TxnRecord>): Map<String, String> {
    val lines = LinkedHashMap<String, MutableList<String>>()
    for (t in txns) {
        val parts = listOf(
            t.smsId, t.ruleId, t.status.id, t.reason, t.amountLkr?.let(::jsNumber), t.currency,
            t.amountOrig?.let(::jsNumber), t.accountKey, t.merchant, t.dateMs.toString(),
        )
        lines.getOrPut(t.month) { mutableListOf() }.add(parts.joinToString("|") { it ?: "" })
    }
    return lines.mapValues { (_, list) -> sha256Hex(list.sorted().joinToString("\n")) }
}

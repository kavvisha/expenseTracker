package com.kavvisha.smsexpensetracker.core.rules

import com.kavvisha.smsexpensetracker.core.AccountKind
import com.kavvisha.smsexpensetracker.core.CategorySource
import com.kavvisha.smsexpensetracker.core.Direction
import com.kavvisha.smsexpensetracker.core.MatchSpans
import com.kavvisha.smsexpensetracker.core.Span
import com.kavvisha.smsexpensetracker.core.SpanField
import com.kavvisha.smsexpensetracker.core.TxnStatus
import com.kavvisha.smsexpensetracker.core.parseAmount
import java.util.regex.Matcher
import java.util.regex.Pattern

// ---------------------------------------------------------------------------
// Whitespace handling (JS \s semantics: includes NBSP and other Unicode spaces)
// ---------------------------------------------------------------------------

internal fun isJsSpace(ch: Char): Boolean = Character.isWhitespace(ch) || Character.isSpaceChar(ch) || ch == '﻿'

/** Collapses whitespace runs to one space and trims. */
internal fun collapseWhitespace(s: String): String {
    val sb = StringBuilder(s.length)
    var lastWasSpace = true
    for (ch in s) {
        if (isJsSpace(ch)) {
            if (!lastWasSpace) sb.append(' ')
            lastWasSpace = true
        } else {
            sb.append(ch)
            lastWasSpace = false
        }
    }
    if (sb.isNotEmpty() && sb[sb.length - 1] == ' ') sb.setLength(sb.length - 1)
    return sb.toString()
}

internal fun Pattern.test(text: CharSequence): Boolean = matcher(text).find()

// ---------------------------------------------------------------------------
// Whitespace normalisation with an offset map back to the original body
// ---------------------------------------------------------------------------

class NormalisedBody(
    val text: String,
    /** map[i] = index in the original body of normalised character i. */
    val map: IntArray,
)

private fun isBodySpace(ch: Char) =
    ch == ' ' || ch == '\n' || ch == '\r' || ch == '\t' || ch == ' ' || ch == '\u000C' || ch == '\u000B'

/** Collapses whitespace runs (incl. newlines) to one space and trims. */
fun normaliseBody(body: String): NormalisedBody {
    val chars = StringBuilder(body.length)
    val map = IntArray(body.length)
    var n = 0
    var lastWasSpace = true // drops leading whitespace
    for (i in body.indices) {
        val ch = body[i]
        if (isBodySpace(ch)) {
            if (lastWasSpace) continue
            chars.append(' ')
            map[n++] = i
            lastWasSpace = true
        } else {
            chars.append(ch)
            map[n++] = i
            lastWasSpace = false
        }
    }
    if (n > 0 && chars[n - 1] == ' ') {
        chars.setLength(n - 1)
        n--
    }
    return NormalisedBody(chars.toString(), map.copyOf(n))
}

private fun toOriginalSpan(norm: NormalisedBody, start: Int, end: Int): Span? {
    if (end <= start || start < 0 || end > norm.map.size) return null
    return Span(norm.map[start], norm.map[end - 1] + 1)
}

// ---------------------------------------------------------------------------
// Parsing
// ---------------------------------------------------------------------------

data class ParsedTxnFields(
    val amount: Double,
    val currency: String,
    /** Merchant/description exactly as captured. */
    val merchantRaw: String?,
    /** Cleaned merchant for display and categorisation. */
    val merchant: String?,
    val accountKind: AccountKind,
    val accountKey: String,
    val account: String,
    /** Last 4 digits of the account/card, when present. */
    val accountLast4: String?,
    val balance: Double?,
    val direction: Direction,
)

sealed class ParsedSms {
    abstract val bank: BankDef?
    abstract val spans: MatchSpans

    class Txn(override val bank: BankDef, val rule: CompiledRule, val fields: ParsedTxnFields, override val spans: MatchSpans) :
        ParsedSms()

    class Ignored(override val bank: BankDef, val ignore: CompiledIgnore, override val spans: MatchSpans) : ParsedSms()

    class Unrecognised(override val bank: BankDef?, override val spans: MatchSpans = emptyMap()) : ParsedSms()
}

fun bankForSender(rules: CompiledRules, address: String): BankDef? = rules.bankBySender[normaliseSender(address)]

private fun Matcher.groupOrNull(name: String): String? = try {
    group(name)
} catch (_: IllegalArgumentException) {
    null
}

private fun last4Digits(raw: String?): String? {
    if (raw == null) return null
    val digits = raw.filter { it in '0'..'9' }
    return if (digits.length >= 3) digits.takeLast(4) else null
}

private fun cardBrand(rules: CompiledRules, raw: String?): String? {
    val bin = raw?.takeWhile { it in '0'..'9' }
    if (bin == null || bin.length < 2) return null
    return rules.cardBrands.firstOrNull { it.first.test(bin) }?.second
}

fun accountKeyFor(bank: BankDef, kind: AccountKind, last4: String?): String = "${bank.id}:${kind.id}:${last4 ?: "?"}"

fun accountLabelFor(bank: BankDef, kind: AccountKind, last4: String?, brand: String?): String {
    if (kind == AccountKind.CARD) {
        if (last4 == null) return "${bank.short} card"
        return "${brand ?: "${bank.short} card"} $last4"
    }
    return if (last4 != null) "${bank.short} $last4" else "${bank.short} account"
}

private fun isEdgeJunk(ch: Char) = isJsSpace(ch) || ch == '.' || ch == ',' || ch == ';' || ch == ':' || ch == '-'

fun cleanMerchant(rule: CompiledRule, raw: String?): String? {
    var m = collapseWhitespace(raw ?: "")
    for (re in rule.merchantCleanup) m = re.matcher(m).replaceFirst("")
    m = m.trim(::isEdgeJunk)
    return m.ifEmpty { null } ?: rule.def.defaultMerchant?.ifEmpty { null }
}

/** Upper-cased, whitespace-collapsed merchant used as the mapping key. */
fun merchantKeyOf(merchant: String?): String? {
    if (merchant.isNullOrEmpty()) return null
    return collapseWhitespace(merchant.uppercase()).ifEmpty { null }
}

private fun normaliseCurrency(raw: String?, fallback: String): String {
    if (raw.isNullOrEmpty()) return fallback
    val up = raw.uppercase().replace(".", "")
    return if (up == "RS") "LKR" else up
}

private fun resolveDirection(rule: CompiledRule, dirRaw: String?, merchantRaw: String?): Direction {
    if (!dirRaw.isNullOrEmpty()) {
        rule.def.directionMap[collapseWhitespace(dirRaw.lowercase())]?.let { return it }
    }
    if (dirRaw.isNullOrEmpty() && merchantRaw != null) {
        rule.directionRules.firstOrNull { it.first.test(merchantRaw) }?.let { return it.second }
    }
    return rule.def.direction
}

private val TXN_FIELDS = listOf(SpanField.AMOUNT, SpanField.CURRENCY, SpanField.MERCHANT, SpanField.ACCOUNT, SpanField.BALANCE)

/** Applies the rules to one message: a transaction, an ignorable message, or unrecognised. */
fun parseSms(rules: CompiledRules, address: String, body: String): ParsedSms {
    val bank = bankForSender(rules, address) ?: return ParsedSms.Unrecognised(null)
    val norm = normaliseBody(body)

    for (rule in rules.rulesByBank[bank.id].orEmpty()) {
        for (pattern in rule.patterns) {
            val m = pattern.re.matcher(norm.text)
            if (!m.find()) continue
            val g = { name: String -> if (name in pattern.groupOrder) m.groupOrNull(name) else null }
            val amount = parseAmount(g("amount")) ?: continue

            val spans = LinkedHashMap<String, Span>()
            for (field in TXN_FIELDS) {
                if (field !in pattern.groupOrder) continue
                val (start, end) = try {
                    m.start(field) to m.end(field)
                } catch (_: IllegalArgumentException) {
                    continue
                }
                if (start < 0) continue
                toOriginalSpan(norm, start, end)?.let { spans[field] = it }
            }
            toOriginalSpan(norm, m.start(), m.end())?.let { spans[SpanField.MATCH] = it }

            val merchantRaw = g("merchant")?.trim()?.ifEmpty { null }
            val accountRaw = g("account")
            val last4 = last4Digits(accountRaw)
            val kind = rule.def.accountKind
            val brand = if (kind == AccountKind.CARD) cardBrand(rules, accountRaw) else null
            return ParsedSms.Txn(
                bank = bank,
                rule = rule,
                spans = spans,
                fields = ParsedTxnFields(
                    amount = amount,
                    currency = normaliseCurrency(g("currency"), rule.def.currency ?: "LKR"),
                    merchantRaw = merchantRaw,
                    merchant = cleanMerchant(rule, merchantRaw),
                    accountKind = kind,
                    accountKey = accountKeyFor(bank, kind, last4),
                    account = accountLabelFor(bank, kind, last4, brand),
                    accountLast4 = last4,
                    balance = parseAmount(g("balance")),
                    direction = resolveDirection(rule, g("dir"), merchantRaw),
                ),
            )
        }
    }

    for (ig in rules.ignore) {
        if (ig.banks != null && bank.id !in ig.banks) continue
        val m = ig.re.matcher(norm.text)
        if (!m.find()) continue
        val span = toOriginalSpan(norm, m.start(), m.end())
        return ParsedSms.Ignored(bank, ig, if (span != null) mapOf(SpanField.MATCH to span) else emptyMap())
    }
    return ParsedSms.Unrecognised(bank)
}

// ---------------------------------------------------------------------------
// Classification
// ---------------------------------------------------------------------------

data class Classification(
    val status: TxnStatus,
    val reason: String?,
    val category: String?,
    val classifierId: String?,
)

fun classify(
    rules: CompiledRules,
    ruleId: String,
    direction: Direction,
    accountKind: AccountKind,
    merchantRaw: String?,
    body: String,
): Classification {
    val merchant = merchantRaw ?: ""
    var normalisedBody: String? = null
    for (c in rules.classification) {
        if (c.rules != null && ruleId !in c.rules) continue
        if (c.def.direction != null && c.def.direction != direction) continue
        if (c.def.accountKind != null && c.def.accountKind != accountKind) continue
        if (c.merchant != null && !c.merchant.test(merchant)) continue
        if (c.body != null) {
            val text = normalisedBody ?: normaliseBody(body).text.also { normalisedBody = it }
            if (!c.body.test(text)) continue
        }
        return Classification(c.def.status, c.def.reason, c.def.category, c.def.id)
    }
    return if (direction == Direction.IN) {
        Classification(TxnStatus.EXCLUDED, "income", null, null)
    } else {
        Classification(TxnStatus.COUNTED, null, null, null)
    }
}

// ---------------------------------------------------------------------------
// Categorisation
// ---------------------------------------------------------------------------

data class KeywordHit(val category: String, val keyword: String)

/** First category (in file order) with a keyword matching the text. */
fun keywordCategory(rules: CompiledRules, text: String?): KeywordHit? {
    if (text.isNullOrEmpty()) return null
    for (cat in rules.categories) {
        for (k in cat.keywords) {
            if (k.re.test(text)) return KeywordHit(cat.def.id, k.source)
        }
    }
    return null
}

data class CategoryDecision(val category: String, val source: CategorySource)

/**
 * Picks a category: user mapping > forced by classification > original
 * purchase (refunds) > keyword map > foreign-currency fallback > rule fallback.
 */
fun decideCategory(
    rules: CompiledRules,
    rule: CompiledRule,
    merchant: String?,
    merchantKey: String?,
    currency: String,
    forced: String?,
    originalCategory: String?,
    userMap: Map<String, String>,
    keywordCache: MutableMap<String, KeywordHit?>? = null,
): CategoryDecision {
    val user = merchantKey?.let { userMap[it] }
    if (user != null && user in rules.categoryById) return CategoryDecision(user, CategorySource.USER)
    if (forced != null) return CategoryDecision(forced, CategorySource.RULE)
    if (originalCategory != null) return CategoryDecision(originalCategory, CategorySource.ORIGINAL)

    val cacheKey = merchantKey ?: ""
    val hit = if (keywordCache != null && keywordCache.containsKey(cacheKey)) {
        keywordCache[cacheKey]
    } else {
        keywordCategory(rules, merchant).also { keywordCache?.put(cacheKey, it) }
    }
    if (hit != null) return CategoryDecision(hit.category, CategorySource.KEYWORD)

    if (currency != "LKR") return CategoryDecision(rules.source.foreignFallbackCategory, CategorySource.FOREIGN)
    val override = if (merchant != null) rule.fallbackOverrides.firstOrNull { it.first.test(merchant) } else null
    return CategoryDecision(
        override?.second ?: rule.def.fallbackCategory ?: rules.source.defaultFallbackCategory,
        CategorySource.FALLBACK,
    )
}

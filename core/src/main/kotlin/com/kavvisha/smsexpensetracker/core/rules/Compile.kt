package com.kavvisha.smsexpensetracker.core.rules

import com.kavvisha.smsexpensetracker.core.AccountKind
import com.kavvisha.smsexpensetracker.core.CategoryGroup
import com.kavvisha.smsexpensetracker.core.Direction
import com.kavvisha.smsexpensetracker.core.TxnStatus
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException

// ---------------------------------------------------------------------------
// Shape of rules.json
// ---------------------------------------------------------------------------

data class BankDef(
    val id: String,
    val name: String,
    /** Short name used in account labels, e.g. 'NTB 1402'. */
    val short: String,
    val senders: List<String>,
)

data class DirectionRuleDef(
    /** Regex tested against the raw merchant/description. */
    val merchant: String,
    val direction: Direction,
)

data class FallbackOverrideDef(val merchant: String, val category: String)

data class ConfirmationOfDef(val rules: List<String>, val windowMinutes: Int)

data class RuleDef(
    val id: String,
    val bank: String,
    val accountKind: AccountKind,
    /** Direction when the message has no `dir` group and no directionRules match. */
    val direction: Direction,
    /** Maps the lower-cased `dir` group (e.g. 'dr', 'debited from') to a direction. */
    val directionMap: Map<String, Direction>,
    /** Used only when there is no `dir` group in the match. */
    val directionRules: List<DirectionRuleDef>,
    /** Regexes removed from the merchant before display/categorisation. */
    val merchantCleanup: List<String>,
    /** Merchant to show when the pattern has no merchant group or it is empty. */
    val defaultMerchant: String?,
    /** Category when no user mapping or keyword matches. */
    val fallbackCategory: String?,
    val fallbackOverrides: List<FallbackOverrideDef>,
    /** This alert usually repeats another rule's transaction; only keep it when no match is found. */
    val confirmationOf: ConfirmationOfDef?,
    /** Currency when the pattern has no currency group. Defaults to LKR. */
    val currency: String?,
    val patterns: List<String>,
)

data class IgnoreDef(val id: String, val reason: String, val pattern: String, val banks: List<String>?)

data class ClassifierDef(
    val id: String,
    val rules: List<String>?,
    val direction: Direction?,
    val accountKind: AccountKind?,
    val merchant: String?,
    val body: String?,
    val status: TxnStatus,
    val reason: String?,
    val category: String?,
)

data class CategoryDef(val id: String, val name: String, val group: CategoryGroup, val keywords: List<String>)

data class CardBrandDef(val prefix: String, val name: String)

data class FxDef(
    /** LKR per unit: bounds for the rate implied by the drop in Available Bal. */
    val plausibleRates: Map<String, ClosedFloatingPointRange<Double>>,
    /** Last resort when no implied rate exists for a currency at all. */
    val defaultRates: Map<String, Double>,
)

data class RulesFile(
    val version: Int,
    val duplicateWindowMinutes: Int,
    val refundLookbackDays: Int,
    val banks: List<BankDef>,
    val cardBrands: List<CardBrandDef>,
    val rules: List<RuleDef>,
    val ignore: List<IgnoreDef>,
    val classification: List<ClassifierDef>,
    val categories: List<CategoryDef>,
    val foreignFallbackCategory: String,
    val defaultFallbackCategory: String,
    val fx: FxDef,
)

// ---------------------------------------------------------------------------
// Compiled form
// ---------------------------------------------------------------------------

class CompiledPattern(
    val re: Pattern,
    /** Named groups in the order they appear in the pattern. */
    val groupOrder: List<String>,
)

class CompiledRule(
    val def: RuleDef,
    val patterns: List<CompiledPattern>,
    val directionRules: List<Pair<Pattern, Direction>>,
    val merchantCleanup: List<Pattern>,
    val fallbackOverrides: List<Pair<Pattern, String>>,
)

class CompiledIgnore(val def: IgnoreDef, val re: Pattern, val banks: Set<String>?)

class CompiledClassifier(val def: ClassifierDef, val rules: Set<String>?, val merchant: Pattern?, val body: Pattern?)

class CompiledKeyword(val source: String, val re: Pattern)

class CompiledCategory(val def: CategoryDef, val keywords: List<CompiledKeyword>)

class CompiledRules(
    val source: RulesFile,
    val banks: Map<String, BankDef>,
    val bankBySender: Map<String, BankDef>,
    val rulesByBank: Map<String, List<CompiledRule>>,
    val rulesById: Map<String, CompiledRule>,
    val ignore: List<CompiledIgnore>,
    val classification: List<CompiledClassifier>,
    val categories: List<CompiledCategory>,
    val categoryById: Map<String, CategoryDef>,
    val cardBrands: List<Pair<Pattern, String>>,
)

class RulesError(message: String) : Exception(message)

/** Field macros so patterns stay readable in JSON. */
val PATTERN_MACROS: Map<String, String> = mapOf(
    "{AMT}" to "(?<amount>\\d[\\d,]*(?:\\.\\d+)?)",
    "{BAL}" to "(?<balance>-?\\d[\\d,]*(?:\\.\\d+)?)",
    "{CUR}" to "(?<currency>[A-Z]{3}\\b|Rs\\.?)",
    "{ACCT}" to "(?<account>[0-9Xx*#]{4,})",
)

private val MACRO = Regex("\\{(AMT|BAL|CUR|ACCT)\\}")
private val GROUP_NAME = Regex("\\(\\?<([A-Za-z_][A-Za-z0-9_]*)>")

fun expandMacros(pattern: String): String = MACRO.replace(pattern) { PATTERN_MACROS.getValue(it.value) }

/** Normalises a sender address so 'Nations SMS' and 'NationsSMS' compare equal. */
fun normaliseSender(address: String): String = address.lowercase().filterNot { it.isWhitespace() }

/** JS `i` flag equivalent: case-insensitive for all of Unicode (e.g. CAFÉ / café). */
internal fun compileRegex(source: String, where: String): Pattern = try {
    Pattern.compile(source, Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE)
} catch (e: PatternSyntaxException) {
    throw RulesError("$where: invalid regular expression (${e.description})")
}

private fun groupOrder(source: String): List<String> = GROUP_NAME.findAll(source).map { it.groupValues[1] }.toList()

// ---------------------------------------------------------------------------
// JSON reading with readable paths ("rules[3].patterns must be an array")
// ---------------------------------------------------------------------------

private class Node(val el: JsonElement?, val path: String) {
    val isMissing get() = el == null || el is JsonNull

    fun obj(): JsonObject = el as? JsonObject ?: throw RulesError("$path must be an object")

    operator fun get(name: String): Node {
        val o = obj()
        return Node(o[name], if (path.isEmpty()) name else "$path.$name")
    }

    fun array(): List<Node> {
        val a = el as? JsonArray ?: throw RulesError("$path must be an array")
        return a.mapIndexed { i, e -> Node(e, "$path[$i]") }
    }

    fun arrayOrEmpty(): List<Node> = if (isMissing) emptyList() else array()

    fun string(): String {
        val p = el as? JsonPrimitive
        if (p == null || !p.isString || p.content.isEmpty()) throw RulesError("$path must be a non-empty string")
        return p.content
    }

    fun stringOrNull(): String? = if (isMissing) null else string()

    fun int(default: Int): Int {
        if (isMissing) return default
        return (el as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull ?: throw RulesError("$path must be a number")
    }

    fun double(): Double =
        (el as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull ?: throw RulesError("$path must be a number")
}

private fun direction(node: Node, where: String): Direction =
    Direction.of((node.el as? JsonPrimitive)?.content) ?: throw RulesError("$where: direction must be \"in\" or \"out\"")

private fun directionOrNull(node: Node, where: String): Direction? = if (node.isMissing) null else direction(node, where)

private fun accountKindOrNull(node: Node, where: String): AccountKind? {
    if (node.isMissing) return null
    return AccountKind.of((node.el as? JsonPrimitive)?.content)
        ?: throw RulesError("$where: accountKind must be \"card\" or \"account\"")
}

private fun parseRulesFile(rootElement: JsonElement): RulesFile {
    val root = Node(rootElement, "")
    if (rootElement !is JsonObject) throw RulesError("Rules file must be a JSON object")

    val banks = root["banks"].array().map { b ->
        BankDef(
            id = b["id"].string(),
            name = b["name"].stringOrNull() ?: b["id"].string(),
            short = b["short"].string(),
            senders = b["senders"].array().map { it.string() },
        )
    }

    val categories = root["categories"].array().mapIndexed { i, c ->
        val groupId = (c["group"].el as? JsonPrimitive)?.content
        CategoryDef(
            id = c["id"].string(),
            name = c["name"].string(),
            group = CategoryGroup.of(groupId)
                ?: throw RulesError("categories[$i].group must be everyday, cash, loan, transfer or not_spending"),
            keywords = c["keywords"].arrayOrEmpty().map { it.string() },
        )
    }

    val rules = root["rules"].array().mapIndexed { i, r ->
        val id = r["id"].string()
        val where = "rules[$i] ($id)"
        val accountKind = accountKindOrNull(r["accountKind"], where)
            ?: throw RulesError("$where: accountKind must be \"card\" or \"account\"")
        val conf = r["confirmationOf"]
        RuleDef(
            id = id,
            bank = r["bank"].string(),
            accountKind = accountKind,
            direction = direction(r["direction"], where),
            directionMap = if (r["directionMap"].isMissing) emptyMap() else
                r["directionMap"].obj().entries.associate { (k, v) -> k to direction(Node(v, "$where.directionMap.$k"), where) },
            directionRules = r["directionRules"].arrayOrEmpty().map {
                DirectionRuleDef(it["merchant"].string(), direction(it["direction"], where))
            },
            merchantCleanup = r["merchantCleanup"].arrayOrEmpty().map { it.string() },
            defaultMerchant = r["defaultMerchant"].stringOrNull(),
            fallbackCategory = r["fallbackCategory"].stringOrNull(),
            fallbackOverrides = r["fallbackOverrides"].arrayOrEmpty().map {
                FallbackOverrideDef(it["merchant"].string(), it["category"].string())
            },
            confirmationOf = if (conf.isMissing) null else ConfirmationOfDef(
                rules = conf["rules"].array().map { it.string() },
                windowMinutes = conf["windowMinutes"].int(30),
            ),
            currency = r["currency"].stringOrNull(),
            patterns = r["patterns"].array().map { it.string() },
        )
    }

    val ignore = root["ignore"].arrayOrEmpty().map { g ->
        IgnoreDef(
            id = g["id"].string(),
            reason = g["reason"].string(),
            pattern = g["pattern"].string(),
            banks = if (g["banks"].isMissing) null else g["banks"].array().map { it.string() },
        )
    }

    val classification = root["classification"].array().mapIndexed { i, c ->
        val id = c["id"].string()
        val where = "classification[$i] ($id)"
        val status = TxnStatus.of((c["status"].el as? JsonPrimitive)?.content)
            ?.takeIf { it != TxnStatus.UNRECOGNISED }
            ?: throw RulesError("$where: status must be counted, excluded or refund")
        ClassifierDef(
            id = id,
            rules = if (c["rules"].isMissing) null else c["rules"].array().map { it.string() },
            direction = directionOrNull(c["direction"], where),
            accountKind = accountKindOrNull(c["accountKind"], where),
            merchant = c["merchant"].stringOrNull(),
            body = c["body"].stringOrNull(),
            status = status,
            reason = c["reason"].stringOrNull(),
            category = c["category"].stringOrNull(),
        )
    }

    val cardBrands = root["cardBrands"].arrayOrEmpty().map { CardBrandDef(it["prefix"].string(), it["name"].string()) }

    val fxNode = root["fx"]
    if (fxNode.el !is JsonObject) throw RulesError("fx section is required")
    val plausible = if (fxNode["plausibleRates"].isMissing) emptyMap() else
        fxNode["plausibleRates"].obj().entries.associate { (cur, v) ->
            val range = Node(v, "fx.plausibleRates.$cur").array()
            if (range.size != 2) throw RulesError("fx.plausibleRates.$cur must be [min, max]")
            cur to range[0].double()..range[1].double()
        }
    val defaults = if (fxNode["defaultRates"].isMissing) emptyMap() else
        fxNode["defaultRates"].obj().entries.associate { (cur, v) -> cur to Node(v, "fx.defaultRates.$cur").double() }

    return RulesFile(
        version = root["version"].int(1),
        duplicateWindowMinutes = root["duplicateWindowMinutes"].int(15),
        refundLookbackDays = root["refundLookbackDays"].int(60),
        banks = banks,
        cardBrands = cardBrands,
        rules = rules,
        ignore = ignore,
        classification = classification,
        categories = categories,
        foreignFallbackCategory = root["foreignFallbackCategory"].string(),
        defaultFallbackCategory = root["defaultFallbackCategory"].string(),
        fx = FxDef(plausible, defaults),
    )
}

// ---------------------------------------------------------------------------
// Compilation
// ---------------------------------------------------------------------------

/**
 * Validates and compiles a rules file. Throws RulesError with a readable
 * message so a broken override can be rejected before it is saved.
 */
fun compileRules(json: String): CompiledRules {
    val element = try {
        Json.parseToJsonElement(json)
    } catch (e: Exception) {
        throw RulesError("Not valid JSON (${e.message?.lineSequence()?.firstOrNull() ?: "parse error"})")
    }
    return compileRules(parseRulesFile(element))
}

fun compileRules(source: RulesFile): CompiledRules {
    val banks = LinkedHashMap<String, BankDef>()
    val bankBySender = HashMap<String, BankDef>()
    for (bank in source.banks) {
        banks[bank.id] = bank
        for (sender in bank.senders) bankBySender[normaliseSender(sender)] = bank
    }

    val categoryById = LinkedHashMap<String, CategoryDef>()
    val categories = source.categories.mapIndexed { i, cat ->
        categoryById[cat.id] = cat
        CompiledCategory(cat, cat.keywords.map { k -> CompiledKeyword(k, compileRegex(k, "categories[$i] keyword \"$k\"")) })
    }
    fun checkCategory(id: String?, where: String) {
        if (id != null && id !in categoryById) throw RulesError("$where: unknown category \"$id\"")
    }
    checkCategory(source.foreignFallbackCategory, "foreignFallbackCategory")
    checkCategory(source.defaultFallbackCategory, "defaultFallbackCategory")

    val rulesByBank = LinkedHashMap<String, MutableList<CompiledRule>>()
    val rulesById = LinkedHashMap<String, CompiledRule>()
    for ((i, def) in source.rules.withIndex()) {
        val where = "rules[$i] (${def.id})"
        if (def.id in rulesById) throw RulesError("$where: duplicate rule id")
        if (def.bank !in banks) throw RulesError("$where: unknown bank \"${def.bank}\"")
        checkCategory(def.fallbackCategory, where)
        val patterns = def.patterns.mapIndexed { j, p ->
            val expanded = expandMacros(p)
            val order = groupOrder(expanded)
            if ("amount" !in order) throw RulesError("$where.patterns[$j] needs an amount group ({AMT})")
            CompiledPattern(compileRegex(expanded, "$where.patterns[$j]"), order)
        }
        val compiled = CompiledRule(
            def = def,
            patterns = patterns,
            directionRules = def.directionRules.mapIndexed { j, r ->
                compileRegex(r.merchant, "$where.directionRules[$j]") to r.direction
            },
            merchantCleanup = def.merchantCleanup.mapIndexed { j, c -> compileRegex(c, "$where.merchantCleanup[$j]") },
            fallbackOverrides = def.fallbackOverrides.mapIndexed { j, o ->
                checkCategory(o.category, "$where.fallbackOverrides[$j]")
                compileRegex(o.merchant, "$where.fallbackOverrides[$j]") to o.category
            },
        )
        rulesById[def.id] = compiled
        rulesByBank.getOrPut(def.bank) { mutableListOf() }.add(compiled)
    }
    for (rule in rulesById.values) {
        for (ref in rule.def.confirmationOf?.rules.orEmpty()) {
            if (ref !in rulesById) throw RulesError("rule ${rule.def.id}: confirmationOf references unknown rule \"$ref\"")
        }
    }

    val ignore = source.ignore.mapIndexed { i, def ->
        CompiledIgnore(def, compileRegex(def.pattern, "ignore[$i] (${def.id})"), def.banks?.toSet())
    }

    val classification = source.classification.mapIndexed { i, def ->
        val where = "classification[$i] (${def.id})"
        checkCategory(def.category, where)
        for (ref in def.rules.orEmpty()) {
            if (ref !in rulesById) throw RulesError("$where: unknown rule \"$ref\"")
        }
        CompiledClassifier(
            def = def,
            rules = def.rules?.toSet(),
            merchant = def.merchant?.let { compileRegex(it, where) },
            body = def.body?.let { compileRegex(it, where) },
        )
    }

    val cardBrands = source.cardBrands.mapIndexed { i, b -> compileRegex(b.prefix, "cardBrands[$i]") to b.name }

    return CompiledRules(
        source = source,
        banks = banks,
        bankBySender = bankBySender,
        rulesByBank = rulesByBank,
        rulesById = rulesById,
        ignore = ignore,
        classification = classification,
        categories = categories,
        categoryById = categoryById,
        cardBrands = cardBrands,
    )
}

// ---------------------------------------------------------------------------
// The user's sender choices
// ---------------------------------------------------------------------------

/**
 * A sender the user turned off, or added and assigned to a bank. Senders in
 * rules.json are on by default and need no choice.
 */
data class SenderChoice(
    /** As shown in the SMS app, e.g. 'NationsSMS'. Compared after normaliseSender. */
    val address: String,
    /** Bank whose message formats apply; required for added senders. */
    val bankId: String?,
    val enabled: Boolean,
)

/**
 * The rules with the user's sender choices applied: turned-off senders are
 * removed and added senders map to their bank. Everything downstream
 * (import filter, parsing, rebuild) reads bankBySender, so this is the only
 * place senders are decided.
 */
fun CompiledRules.withSenderChoices(choices: List<SenderChoice>): CompiledRules {
    if (choices.isEmpty()) return this
    val senders = HashMap(bankBySender)
    for (choice in choices) {
        val key = normaliseSender(choice.address)
        if (!choice.enabled) {
            senders.remove(key)
        } else {
            val bank = choice.bankId?.let { banks[it] } ?: continue
            senders[key] = bank
        }
    }
    return copy(bankBySender = senders)
}

/**
 * The rules plus the user's own categories. They have no keywords, so the app
 * never picks them by itself: they are used only when the user assigns a
 * vendor to them. Ids that clash with an existing category are ignored.
 */
fun CompiledRules.withExtraCategories(extra: List<CategoryDef>): CompiledRules {
    val fresh = extra.filter { it.id !in categoryById }
    if (fresh.isEmpty()) return this
    val byId = LinkedHashMap(categoryById)
    for (c in fresh) byId[c.id] = c
    return copy(
        categories = categories + fresh.map { CompiledCategory(it.copy(keywords = emptyList()), emptyList()) },
        categoryById = byId,
    )
}

private fun CompiledRules.copy(
    bankBySender: Map<String, BankDef> = this.bankBySender,
    categories: List<CompiledCategory> = this.categories,
    categoryById: Map<String, CategoryDef> = this.categoryById,
) = CompiledRules(
    source = source,
    banks = banks,
    bankBySender = bankBySender,
    rulesByBank = rulesByBank,
    rulesById = rulesById,
    ignore = ignore,
    classification = classification,
    categories = categories,
    categoryById = categoryById,
    cardBrands = cardBrands,
)

private const val BUILTIN_RESOURCE = "/com/kavvisha/smsexpensetracker/core/rules/rules.json"

/** The bundled rules.json as text. */
val builtinRulesJson: String by lazy {
    val stream = CompiledRules::class.java.getResourceAsStream(BUILTIN_RESOURCE)
        ?: error("Bundled rules.json is missing")
    stream.use { it.readBytes().toString(Charsets.UTF_8) }
}

private val builtinCompiled: CompiledRules by lazy { compileRules(builtinRulesJson) }

fun builtinRules(): CompiledRules = builtinCompiled

/** Compiles an override JSON string, falling back to the bundled rules when absent. */
fun rulesFromOverride(json: String?): CompiledRules = if (json.isNullOrEmpty()) builtinRules() else compileRules(json)

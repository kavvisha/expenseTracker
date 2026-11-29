package com.kavvisha.smsexpensetracker.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kavvisha.smsexpensetracker.core.BalanceGapRecord
import com.kavvisha.smsexpensetracker.core.CategoryGroup
import com.kavvisha.smsexpensetracker.core.TxnStatus
import com.kavvisha.smsexpensetracker.core.dayOf
import com.kavvisha.smsexpensetracker.core.db.GUESSED_SOURCES
import com.kavvisha.smsexpensetracker.core.db.TxnRow
import com.kavvisha.smsexpensetracker.core.db.groupOf
import com.kavvisha.smsexpensetracker.core.db.monthGaps
import com.kavvisha.smsexpensetracker.core.db.monthTransactions
import com.kavvisha.smsexpensetracker.core.db.monthVerifiedAt
import com.kavvisha.smsexpensetracker.core.formatDateTime
import com.kavvisha.smsexpensetracker.core.formatDayHeader
import com.kavvisha.smsexpensetracker.core.formatDayMonth
import com.kavvisha.smsexpensetracker.core.formatMoney
import com.kavvisha.smsexpensetracker.core.monthLabel
import com.kavvisha.smsexpensetracker.core.rules.CompiledRules
import com.kavvisha.smsexpensetracker.ui.AppViewModel
import com.kavvisha.smsexpensetracker.ui.DialogState
import com.kavvisha.smsexpensetracker.ui.categoryName
import com.kavvisha.smsexpensetracker.ui.isNotCounted
import com.kavvisha.smsexpensetracker.ui.components.AppCard
import com.kavvisha.smsexpensetracker.ui.components.Chip
import com.kavvisha.smsexpensetracker.ui.components.SectionTitle
import com.kavvisha.smsexpensetracker.ui.components.SegmentOption
import com.kavvisha.smsexpensetracker.ui.components.Segmented
import com.kavvisha.smsexpensetracker.ui.components.TxnRowView
import com.kavvisha.smsexpensetracker.ui.components.TxnSheet
import com.kavvisha.smsexpensetracker.ui.reasonLabel
import com.kavvisha.smsexpensetracker.ui.theme.LocalPalette
import com.kavvisha.smsexpensetracker.ui.theme.Radius
import com.kavvisha.smsexpensetracker.ui.theme.Space
import com.kavvisha.smsexpensetracker.ui.theme.Tabular
import kotlin.math.abs

private class MonthData(val rows: List<TxnRow>, val gaps: List<BalanceGapRecord>, val verifiedAt: Long?)

private class CategoryTotal(val id: String, val counted: Boolean, var total: Double = 0.0, var count: Int = 0)

private class Totals(
    var everyday: Double = 0.0,
    var cash: Double = 0.0,
    var loans: Double = 0.0,
    var transfers: Double = 0.0,
    var total: Double = 0.0,
    /** Spending in "not counted" categories (e.g. credit card payments), outside every total. */
    var notCounted: Double = 0.0,
    var byCategory: List<CategoryTotal> = emptyList(),
)

private class DaySection(val key: String, val title: String, var total: Double = 0.0, val rows: MutableList<TxnRow> = mutableListOf())

private fun counts(status: TxnStatus) = status == TxnStatus.COUNTED || status == TxnStatus.REFUND

@Composable
private fun GapBanner(gap: BalanceGapRecord, onClick: () -> Unit) {
    val c = LocalPalette.current
    val missingDebit = gap.gapLkr < 0
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = Space.md)
            .clip(RoundedCornerShape(Radius.md))
            .background(c.dangerBg)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(Space.md),
    ) {
        Text(
            "⚠ Balance gap of ${formatMoney(abs(gap.gapLkr))} on ${gap.account} between ${formatDayMonth(gap.fromDateMs)} and ${formatDayMonth(gap.toDateMs)}",
            color = c.danger,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            "Expected ${formatMoney(gap.expectedBalance)}, SMS says ${formatMoney(gap.actualBalance)}. " +
                (if (missingDebit) "A debit may be missing or mis-read." else "A credit or reversal may be missing or mis-read.") +
                " Tap to see the SMS.",
            color = c.danger,
            fontSize = 12.sp,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
private fun Stat(label: String, value: Double, modifier: Modifier) {
    val c = LocalPalette.current
    Column(modifier) {
        Text(label, color = c.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            formatMoney(value, "LKR", 0),
            color = c.text,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            style = Tabular,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun MonthScreen(
    vm: AppViewModel,
    rules: CompiledRules,
    version: Int,
    month: String,
    onBack: () -> Unit,
    onOpenVendors: () -> Unit,
) {
    val c = LocalPalette.current
    var tab by rememberSaveable { mutableStateOf(TxnStatus.COUNTED) }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var reason by rememberSaveable { mutableStateOf<String?>(null) }
    var newestFirst by rememberSaveable { mutableStateOf(true) }
    var selectedSms by rememberSaveable { mutableStateOf<String?>(null) }

    val data by produceState<MonthData?>(null, version, month) {
        value = vm.read { db -> MonthData(monthTransactions(db, month), monthGaps(db, month), monthVerifiedAt(db, month)) }
    }
    val txns = data?.rows
    val gaps = data?.gaps.orEmpty()
    val verifiedAt = data?.verifiedAt

    val statusCounts = remember(txns) { TxnStatus.entries.associateWith { s -> txns.orEmpty().count { it.txn.status == s } } }

    val totals = remember(txns, rules) {
        val t = Totals()
        val byCat = LinkedHashMap<String, CategoryTotal>()
        for (row in txns.orEmpty()) {
            if (!counts(row.txn.status)) continue
            val amount = row.txn.amountLkr ?: 0.0
            val group = groupOf(rules, row.txn.category)
            val id = row.txn.category ?: "uncategorised"
            val entry = byCat.getOrPut(id) { CategoryTotal(id, group.counts) }
            entry.total += amount
            entry.count++
            if (!group.counts) {
                t.notCounted += amount
                continue
            }
            t.total += amount
            when (group) {
                CategoryGroup.CASH -> t.cash += amount
                CategoryGroup.LOAN -> t.loans += amount
                CategoryGroup.TRANSFER -> t.transfers += amount
                CategoryGroup.EVERYDAY -> t.everyday += amount
                CategoryGroup.NOT_SPENDING -> Unit
            }
        }
        // Counted categories by amount, then the not-counted ones.
        t.byCategory = byCat.values.sortedWith(compareByDescending<CategoryTotal> { it.counted }.thenByDescending { it.total })
        t
    }

    // Vendors with spending this month, and those whose category was only guessed.
    val vendorCounts = remember(txns) {
        val spending = txns.orEmpty().filter { counts(it.txn.status) && it.txn.merchantKey != null }
        spending.mapNotNull { it.txn.merchantKey }.distinct().size to
            spending.filter { it.txn.categorySource in GUESSED_SOURCES }.mapNotNull { it.txn.merchantKey }.distinct().size
    }

    val reasons = remember(txns) {
        txns.orEmpty().filter { it.txn.status == TxnStatus.EXCLUDED }
            .groupingBy { it.txn.reason ?: "" }.eachCount()
            .entries.sortedByDescending { it.value }
    }

    val sections = remember(txns, tab, category, reason, newestFirst, rules) {
        val rows = txns.orEmpty().filter { r ->
            val t = r.txn
            if (t.status != tab) return@filter false
            if (category != null && counts(tab) && (t.category ?: "uncategorised") != category) return@filter false
            if (reason != null && tab == TxnStatus.EXCLUDED && (t.reason ?: "") != reason) return@filter false
            true
        }.let { if (newestFirst) it else it.reversed() }
        val byDay = LinkedHashMap<String, DaySection>()
        for (r in rows) {
            val key = dayOf(r.txn.dateMs)
            val s = byDay.getOrPut(key) { DaySection(key, formatDayHeader(r.txn.dateMs)) }
            s.rows.add(r)
            if (counts(r.txn.status) && !isNotCounted(rules, r.txn.category)) s.total += r.txn.amountLkr ?: 0.0
        }
        byDay.values.toList()
    }

    val selected = selectedSms?.let { id -> txns?.firstOrNull { it.txn.smsId == id } }

    fun onToggleVerified(value: Boolean) {
        if (!value) {
            vm.setVerified(month, false)
            return
        }
        val issues = buildList {
            if (gaps.isNotEmpty()) add("${gaps.size} unresolved balance gap${if (gaps.size > 1) "s" else ""}")
            val unrecognised = statusCounts[TxnStatus.UNRECOGNISED] ?: 0
            if (unrecognised > 0) add("$unrecognised unrecognised SMS")
        }
        if (issues.isEmpty()) {
            vm.setVerified(month, true)
            return
        }
        // Open question 9.4 in the spec: warn rather than block, so a known gap
        // (e.g. a fee the bank never texts about) does not stop verification.
        vm.showDialog(
            DialogState(
                title = "Mark as verified?",
                message = "This month still has ${issues.joinToString(" and ")}.",
                confirmLabel = "Mark verified",
                dismissLabel = "Cancel",
                onConfirm = { vm.setVerified(month, true) },
            ),
        )
    }

    fun pickCategory(id: String) {
        val next = if (category == id) null else id
        category = next
        if (next != null && !counts(tab)) tab = TxnStatus.COUNTED
    }

    val maxCategory = maxOf(1.0, totals.byCategory.filter { it.counted }.maxOfOrNull { abs(it.total) } ?: 1.0)

    Scaffold(
        containerColor = c.bg,
        topBar = {
            TopAppBar(
                title = { Text(monthLabel(month), fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = c.bg, titleContentColor = c.text, navigationIconContentColor = c.text,
                ),
            )
        },
    ) { inner ->
        LazyColumn(
            contentPadding = PaddingValues(top = inner.calculateTopPadding(), bottom = inner.calculateBottomPadding() + Space.xl),
            modifier = Modifier.fillMaxSize(),
        ) {
            item("header") {
                Column(Modifier.padding(start = Space.lg, end = Space.lg, top = Space.lg)) {
                    for (g in gaps) {
                        GapBanner(g) {
                            txns?.firstOrNull { it.txn.id == g.toTxn }?.let { selectedSms = it.txn.smsId }
                        }
                    }

                    AppCard(Modifier.padding(bottom = Space.md)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (verifiedAt != null) "✓ Verified" else "Not verified yet",
                                    color = c.text,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    if (verifiedAt != null) {
                                        "Marked on ${formatDateTime(verifiedAt)}. A later import that changes this month clears it."
                                    } else {
                                        "Check the lists below against your SMS, then mark the month verified."
                                    },
                                    color = c.muted,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                            Switch(
                                checked = verifiedAt != null,
                                onCheckedChange = { onToggleVerified(it) },
                                enabled = data != null,
                                colors = SwitchDefaults.colors(
                                    checkedTrackColor = c.success,
                                    checkedThumbColor = c.card,
                                    uncheckedTrackColor = c.chip,
                                    uncheckedThumbColor = c.muted,
                                    uncheckedBorderColor = c.muted,
                                ),
                                modifier = Modifier.semantics { contentDescription = "Month verified" },
                            )
                        }
                    }

                    AppCard {
                        Text("Everyday spending", color = c.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            formatMoney(totals.everyday),
                            color = c.text,
                            fontSize = 40.sp,
                            fontWeight = FontWeight.ExtraBold,
                            style = Tabular,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.md), modifier = Modifier.padding(top = Space.lg)) {
                            Stat("Cash (ATM)", totals.cash, Modifier.weight(1f))
                            Stat("Loans", totals.loans, Modifier.weight(1f))
                            Stat("Transfers out", totals.transfers, Modifier.weight(1f))
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = c.border, modifier = Modifier.padding(top = Space.lg))
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.md), modifier = Modifier.padding(top = Space.md)) {
                            Text("Month total (counted + refunds)", color = c.muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
                            Text(formatMoney(totals.total), color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, style = Tabular)
                        }
                        if (totals.notCounted != 0.0) {
                            Row(horizontalArrangement = Arrangement.spacedBy(Space.md), modifier = Modifier.padding(top = Space.sm)) {
                                Text(
                                    "Not counted (credit card payments etc.)",
                                    color = c.muted,
                                    fontSize = 12.sp,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(formatMoney(totals.notCounted), color = c.muted, fontSize = 12.sp, style = Tabular)
                            }
                        }
                    }

                    if (vendorCounts.first > 0) {
                        val (vendorTotal, guessed) = vendorCounts
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Space.md),
                            modifier = Modifier
                                .padding(top = Space.md)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(Radius.lg))
                                .background(if (guessed > 0) c.warningBg else c.card)
                                .clickable(role = Role.Button, onClick = onOpenVendors)
                                .padding(Space.lg),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Vendors & categories", color = c.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    if (guessed > 0) {
                                        "$guessed of $vendorTotal vendors have a guessed category. Assign them once for every month."
                                    } else {
                                        "All $vendorTotal vendors have a category. Review or change them."
                                    },
                                    color = if (guessed > 0) c.warning else c.muted,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                            Text("›", color = c.accent, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    if (totals.byCategory.isNotEmpty()) {
                        SectionTitle("By category" + if (category != null) " · tap again to clear" else "")
                        AppCard(Modifier) {
                            for (x in totals.byCategory) {
                                val active = category == x.id
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(Space.md),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(Radius.sm))
                                        .background(if (active) c.chip else c.card)
                                        .clickable(role = Role.Button) { pickCategory(x.id) }
                                        .padding(vertical = 8.dp, horizontal = 6.dp),
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                                            Text(
                                                categoryName(rules, x.id) + if (x.counted) "" else " · not counted",
                                                color = if (active) c.accent else if (x.counted) c.text else c.muted,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Text(
                                                formatMoney(x.total, "LKR", 0),
                                                color = c.text,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                style = Tabular,
                                            )
                                        }
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .height(4.dp)
                                                .clip(RoundedCornerShape(2.dp))
                                                .background(c.chip),
                                        ) {
                                            Box(
                                                Modifier
                                                    .fillMaxWidth((abs(x.total) / maxCategory).toFloat().coerceIn(0f, 1f))
                                                    .height(4.dp)
                                                    .clip(RoundedCornerShape(2.dp))
                                                    .background(if (active) c.accent else c.muted),
                                            )
                                        }
                                    }
                                    Text(
                                        x.count.toString(),
                                        color = c.muted,
                                        fontSize = 12.sp,
                                        textAlign = TextAlign.End,
                                        modifier = Modifier.width(28.dp),
                                    )
                                }
                            }
                        }
                    }

                    SectionTitle("Every bank SMS this month")
                    Segmented(
                        options = listOf(
                            SegmentOption(TxnStatus.COUNTED, "Counted", statusCounts[TxnStatus.COUNTED]),
                            SegmentOption(TxnStatus.EXCLUDED, "Excluded", statusCounts[TxnStatus.EXCLUDED]),
                            SegmentOption(TxnStatus.REFUND, "Refunds", statusCounts[TxnStatus.REFUND]),
                            SegmentOption(TxnStatus.UNRECOGNISED, "Unrecognised", statusCounts[TxnStatus.UNRECOGNISED]),
                        ),
                        value = tab,
                        onChange = {
                            tab = it
                            reason = null
                        },
                    )
                    if (tab == TxnStatus.EXCLUDED && reasons.size > 1) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(Space.sm),
                            contentPadding = PaddingValues(vertical = Space.md),
                        ) {
                            item { Chip("All", reason == null) { reason = null } }
                            items(reasons, key = { it.key }) { (r, n) ->
                                Chip("${reasonLabel(r).ifEmpty { "Other" }} $n", reason == r) { reason = if (reason == r) null else r }
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = Space.md)) {
                        Text(
                            if (category != null && counts(tab)) "Filtered: ${categoryName(rules, category)}" else "",
                            color = c.muted,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            "${if (newestFirst) "Newest first" else "Oldest first"} ⇅",
                            color = c.accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(Radius.sm))
                                .clickable(role = Role.Button) { newestFirst = !newestFirst }
                                .padding(4.dp),
                        )
                    }
                }
            }

            if (txns != null && sections.isEmpty()) {
                item("empty") {
                    Text(
                        "Nothing in this list.",
                        color = c.muted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(Space.xl),
                    )
                }
            }

            for (section in sections) {
                stickyHeader(key = "day-${section.key}") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(c.bg)
                            .padding(horizontal = Space.lg, vertical = 6.dp),
                    ) {
                        Text(section.title, color = c.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        if (counts(tab)) {
                            Text(formatMoney(section.total), color = c.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold, style = Tabular)
                        }
                    }
                }
                items(section.rows, key = { it.txn.smsId }) { row ->
                    TxnRowView(row, rules) { selectedSms = it.txn.smsId }
                }
            }
        }
    }

    TxnSheet(selected, vm, rules, version) { selectedSms = null }
}

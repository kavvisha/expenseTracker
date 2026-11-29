package com.kavvisha.smsexpensetracker.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kavvisha.smsexpensetracker.core.Period
import com.kavvisha.smsexpensetracker.core.db.CategoryTotal
import com.kavvisha.smsexpensetracker.core.db.PeriodSummary
import com.kavvisha.smsexpensetracker.core.db.TxnRow
import com.kavvisha.smsexpensetracker.core.db.periodSummary
import com.kavvisha.smsexpensetracker.core.db.periodTransactions
import com.kavvisha.smsexpensetracker.core.db.transactionBySms
import com.kavvisha.smsexpensetracker.core.formatDate
import com.kavvisha.smsexpensetracker.core.formatMoney
import com.kavvisha.smsexpensetracker.core.monthShortLabel
import com.kavvisha.smsexpensetracker.core.rangeLabel
import com.kavvisha.smsexpensetracker.core.rules.CompiledRules
import com.kavvisha.smsexpensetracker.ui.AppViewModel
import com.kavvisha.smsexpensetracker.ui.categoryName
import com.kavvisha.smsexpensetracker.ui.components.AppCard
import com.kavvisha.smsexpensetracker.ui.components.Chip
import com.kavvisha.smsexpensetracker.ui.components.SectionTitle
import com.kavvisha.smsexpensetracker.ui.components.TxnRowView
import com.kavvisha.smsexpensetracker.ui.components.TxnSheet
import com.kavvisha.smsexpensetracker.ui.plural
import com.kavvisha.smsexpensetracker.ui.theme.LocalPalette
import com.kavvisha.smsexpensetracker.ui.theme.Radius
import com.kavvisha.smsexpensetracker.ui.theme.Space
import com.kavvisha.smsexpensetracker.ui.theme.Tabular
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
private fun Bar(fraction: Float, active: Boolean) {
    val c = LocalPalette.current
    Box(
        Modifier
            .fillMaxWidth()
            .height(3.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(c.chip),
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(3.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(c.text),
        )
    }
}

@Composable
private fun StatCell(label: String, value: Double, modifier: Modifier) {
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

@Composable
private fun CategoryRow(x: CategoryTotal, s: PeriodSummary, rules: CompiledRules, max: Double, onClick: () -> Unit) {
    val c = LocalPalette.current
    val share = when {
        !x.counted -> "not counted"
        s.total > 0 && x.total > 0 -> "${(x.total / s.total * 100).roundToInt()}%"
        else -> ""
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.md),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.sm))
            .clickable(role = Role.Button, onClickLabel = "Show transactions", onClick = onClick)
            .padding(vertical = 9.dp, horizontal = 6.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.md), verticalAlignment = Alignment.Bottom) {
                Text(
                    categoryName(rules, x.category),
                    color = if (x.counted) c.text else c.muted,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    formatMoney(x.total, "LKR", 0),
                    color = if (x.counted) c.text else c.muted,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = Tabular,
                )
            }
            if (x.counted) Bar((abs(x.total) / max).toFloat(), active = false)
            Text(
                listOf(share, plural(x.count, "transaction")).filter { it.isNotEmpty() }.joinToString(" · "),
                color = c.muted,
                fontSize = 12.sp,
            )
        }
        Text("›", color = c.accent, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}

/**
 * Spending by category over a chosen period: presets for this year, last
 * year and the last 2–11 months, or any custom range of days.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimelineScreen(
    vm: AppViewModel,
    rules: CompiledRules,
    version: Int,
    onBack: () -> Unit,
    onOpenMonth: (String) -> Unit,
    onOpenVendors: () -> Unit,
) {
    val c = LocalPalette.current
    var periodId by rememberSaveable { mutableStateOf(Period.ThisYear.id) }
    var lastN by rememberSaveable { mutableIntStateOf(6) }
    var monthsMenu by remember { mutableStateOf(false) }
    var pickingRange by remember { mutableStateOf(false) }
    var openCategory by rememberSaveable { mutableStateOf<String?>(null) }
    var openCategoryShown by rememberSaveable { mutableStateOf(false) }
    var selectedSms by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedRow by produceState<TxnRow?>(null, selectedSms, version) {
        value = selectedSms?.let { id -> vm.read { transactionBySms(it, id) } }
    }

    val period = Period.parse(periodId) ?: Period.ThisYear
    val now = remember(version, periodId) { System.currentTimeMillis() }
    val range = period.range(now)
    val summary by produceState<PeriodSummary?>(null, version, periodId, rules) {
        value = vm.read { periodSummary(it, rules, range) }
    }

    Scaffold(
        containerColor = c.bg,
        topBar = {
            TopAppBar(
                title = { Text("Categories", fontSize = 28.sp, fontWeight = FontWeight.SemiBold) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = c.bg, titleContentColor = c.text, navigationIconContentColor = c.text,
                ),
            )
        },
    ) { inner ->
        LazyColumn(
            contentPadding = PaddingValues(
                start = Space.lg, end = Space.lg, top = inner.calculateTopPadding() + Space.lg,
                bottom = inner.calculateBottomPadding() + Space.xl,
            ),
            modifier = Modifier.fillMaxSize(),
        ) {
            item("presets") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                    Chip("This year", period == Period.ThisYear) { periodId = Period.ThisYear.id }
                    Chip("Last year", period == Period.LastYear) { periodId = Period.LastYear.id }
                    Box {
                        val active = period is Period.LastMonths
                        val n = (period as? Period.LastMonths)?.months ?: lastN
                        Chip("Last $n months ▾", active) { monthsMenu = true }
                        DropdownMenu(expanded = monthsMenu, onDismissRequest = { monthsMenu = false }, containerColor = c.card) {
                            for (m in Period.LAST_MONTH_CHOICES) {
                                DropdownMenuItem(
                                    text = { Text("Last $m months", color = if (active && m == n) c.accent else c.text) },
                                    onClick = {
                                        lastN = m
                                        periodId = Period.LastMonths(m).id
                                        monthsMenu = false
                                    },
                                )
                            }
                        }
                    }
                    Chip(if (period is Period.Custom) "Custom ▾" else "Custom…", period is Period.Custom) { pickingRange = true }
                }
            }

            item("range") {
                val s = summary
                Column(Modifier.padding(top = Space.lg, bottom = Space.md)) {
                    Text(rangeLabel(range), color = c.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(
                        listOfNotNull(
                            plural(s?.byMonth?.size ?: 0, "month"),
                            s?.let { plural(it.txnCount, "transaction") },
                        ).joinToString(" · "),
                        color = c.muted,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    val from = s?.dataFromMs
                    if (from != null && from > range.fromMs) {
                        Text(
                            "Your SMS data starts on ${formatDate(from)}; earlier days in this period have no data.",
                            color = c.warning,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }

            val s = summary
            if (s != null && s.txnCount == 0) {
                item("empty") {
                    AppCard {
                        Text(
                            "No spending in this period.",
                            color = c.muted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(Space.lg),
                        )
                    }
                }
            }

            if (s != null && s.txnCount > 0) {
                item("totals") {
                    AppCard {
                        Text("Everyday spending", color = c.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            formatMoney(s.everyday),
                            color = c.text,
                            fontSize = 40.sp,
                            fontWeight = FontWeight.ExtraBold,
                            style = Tabular,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.md), modifier = Modifier.padding(top = Space.lg)) {
                            StatCell("Cash (ATM)", s.cash, Modifier.weight(1f))
                            StatCell("Loans", s.loans, Modifier.weight(1f))
                            StatCell("Transfers out", s.transfers, Modifier.weight(1f))
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = c.border, modifier = Modifier.padding(top = Space.lg))
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.md), modifier = Modifier.padding(top = Space.md)) {
                            Text("Total (counted + refunds)", color = c.muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
                            Text(formatMoney(s.total), color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, style = Tabular)
                        }
                        if (s.notCounted != 0.0) {
                            Row(horizontalArrangement = Arrangement.spacedBy(Space.md), modifier = Modifier.padding(top = Space.sm)) {
                                Text("Not counted (credit card payments etc.)", color = c.muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                Text(formatMoney(s.notCounted), color = c.muted, fontSize = 12.sp, style = Tabular)
                            }
                        }
                        val monthsWithSpending = s.byMonth.count { it.count > 0 }
                        if (monthsWithSpending > 1) {
                            Text(
                                "Average ${formatMoney(s.total / monthsWithSpending, "LKR", 0)} a month " +
                                    "(${plural(monthsWithSpending, "month")} with spending)",
                                color = c.muted,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }

                item("categories") {
                    SectionTitle("By category · tap for transactions")
                    AppCard(Modifier.padding(bottom = Space.sm)) {
                        val max = maxOf(1.0, s.byCategory.filter { it.counted }.maxOfOrNull { abs(it.total) } ?: 1.0)
                        for (x in s.byCategory) {
                            CategoryRow(x, s, rules, max) {
                                openCategory = x.category
                                openCategoryShown = true
                            }
                        }
                    }
                    if (s.guessedVendors > 0) {
                        Text(
                            "${plural(s.guessedVendors, "vendor")} in this period only have a guessed category. Assign them ›",
                            color = c.warning,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 18.sp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(Radius.sm))
                                .clickable(role = Role.Button, onClick = onOpenVendors)
                                .padding(vertical = 6.dp),
                        )
                    }
                }

                item("months") {
                    SectionTitle("By month · tap to open")
                    AppCard {
                        val max = maxOf(1.0, s.byMonth.maxOfOrNull { abs(it.total) } ?: 1.0)
                        for (m in s.byMonth.reversed()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(Space.md),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(Radius.sm))
                                    .clickable(enabled = m.count > 0, role = Role.Button) { onOpenMonth(m.month) }
                                    .padding(vertical = 8.dp, horizontal = 6.dp),
                            ) {
                                Text(monthShortLabel(m.month), color = c.text, fontSize = 13.sp, modifier = Modifier.width(76.dp))
                                Box(Modifier.weight(1f)) { Bar((abs(m.total) / max).toFloat(), active = true) }
                                Text(
                                    if (m.count > 0) formatMoney(m.total, "LKR", 0) else "—",
                                    color = if (m.count > 0) c.text else c.muted,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    style = Tabular,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.width(110.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (pickingRange) {
        val todayPicker = remember { Period.dayToPickerDate(System.currentTimeMillis()) }
        val state = rememberDateRangePickerState(
            initialSelectedStartDateMillis = Period.dayToPickerDate(range.fromMs),
            initialSelectedEndDateMillis = Period.dayToPickerDate(range.toMs),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= todayPicker
            },
        )
        val pickerColors = DatePickerDefaults.colors(
            containerColor = c.card,
            selectedDayContainerColor = c.accent,
            selectedDayContentColor = c.accentText,
            todayDateBorderColor = c.accent,
            todayContentColor = c.accent,
            dayInSelectionRangeContainerColor = c.accent.copy(alpha = 0.16f),
            dayInSelectionRangeContentColor = c.text,
        )
        DatePickerDialog(
            onDismissRequest = { pickingRange = false },
            colors = pickerColors,
            confirmButton = {
                val start = state.selectedStartDateMillis
                val end = state.selectedEndDateMillis ?: start
                TextButton(
                    enabled = start != null,
                    onClick = {
                        if (start != null && end != null) {
                            periodId = Period.Custom(Period.pickerDateToDayStart(start), Period.pickerDateToDayStart(end)).id
                        }
                        pickingRange = false
                    },
                ) { Text("Show", color = c.accent, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = { TextButton(onClick = { pickingRange = false }) { Text("Cancel", color = c.muted) } },
        ) {
            DateRangePicker(state = state, colors = pickerColors, modifier = Modifier.weight(1f))
        }
    }

    if (openCategoryShown) {
        val category = openCategory
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val rows by produceState<List<TxnRow>?>(null, category, periodId, version) {
            value = vm.read { periodTransactions(it, range, category) }
        }
        val total = summary?.byCategory?.firstOrNull { it.category == category }
        ModalBottomSheet(onDismissRequest = { openCategoryShown = false }, sheetState = sheetState, containerColor = c.card) {
            LazyColumn(Modifier.navigationBarsPadding()) {
                item("head") {
                    Column(Modifier.padding(start = Space.lg, end = Space.lg, bottom = Space.md)) {
                        Text(categoryName(rules, category), color = c.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text(
                            listOfNotNull(
                                total?.let { formatMoney(it.total) },
                                total?.let { plural(it.count, "transaction") },
                                rangeLabel(range),
                            ).joinToString(" · "),
                            color = c.muted,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = c.border)
                }
                items(rows.orEmpty(), key = { it.txn.smsId }) { row ->
                    Column {
                        Text(
                            formatDate(row.txn.dateMs),
                            color = c.muted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(c.bg)
                                .padding(horizontal = Space.lg, vertical = 3.dp),
                        )
                        TxnRowView(row, rules) {
                            selectedSms = it.txn.smsId
                            openCategoryShown = false
                        }
                    }
                }
            }
        }
    }

    TxnSheet(selectedRow.takeIf { selectedSms != null }, vm, rules, version) { selectedSms = null }
}

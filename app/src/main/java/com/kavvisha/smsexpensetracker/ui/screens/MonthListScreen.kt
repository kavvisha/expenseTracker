package com.kavvisha.smsexpensetracker.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kavvisha.smsexpensetracker.core.db.ImportMode
import com.kavvisha.smsexpensetracker.core.db.MonthSummary
import com.kavvisha.smsexpensetracker.core.db.StateKeys
import com.kavvisha.smsexpensetracker.core.db.getState
import com.kavvisha.smsexpensetracker.core.db.getWatermark
import com.kavvisha.smsexpensetracker.core.db.guessedVendorCount
import com.kavvisha.smsexpensetracker.core.db.monthSummaries
import com.kavvisha.smsexpensetracker.core.formatDateTime
import com.kavvisha.smsexpensetracker.core.formatMoney
import com.kavvisha.smsexpensetracker.core.formatMoneyShort
import com.kavvisha.smsexpensetracker.core.monthLabel
import com.kavvisha.smsexpensetracker.core.rules.CompiledRules
import com.kavvisha.smsexpensetracker.ui.AppViewModel
import com.kavvisha.smsexpensetracker.ui.ImportActions
import com.kavvisha.smsexpensetracker.ui.components.AppButton
import com.kavvisha.smsexpensetracker.ui.components.AppCard
import com.kavvisha.smsexpensetracker.ui.components.Badge
import com.kavvisha.smsexpensetracker.ui.components.BadgeTone
import com.kavvisha.smsexpensetracker.ui.components.ButtonKind
import com.kavvisha.smsexpensetracker.ui.components.SetupGuide
import com.kavvisha.smsexpensetracker.ui.plural
import com.kavvisha.smsexpensetracker.ui.theme.LocalPalette
import com.kavvisha.smsexpensetracker.ui.theme.Radius
import com.kavvisha.smsexpensetracker.ui.theme.Space
import com.kavvisha.smsexpensetracker.ui.theme.Tabular

private class MonthListData(val months: List<MonthSummary>, val folderName: String?, val watermark: Long?, val guessedVendors: Int)

@Composable
private fun MonthRow(m: MonthSummary, onClick: () -> Unit) {
    val c = LocalPalette.current
    val warnings = buildList {
        if (m.unrecognised > 0) add("${m.unrecognised} unrecognised" to BadgeTone.DANGER)
        if (m.gaps > 0) add("${plural(m.gaps, "balance gap")}" to BadgeTone.DANGER)
        if (m.estimated > 0) add("${m.estimated} estimated FX" to BadgeTone.WARNING)
        if (m.vendorsToCategorise > 0) add("${plural(m.vendorsToCategorise, "vendor")} to categorise" to BadgeTone.WARNING)
    }
    val shape = RoundedCornerShape(Radius.lg)
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .background(c.card)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(Space.lg),
    ) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
            Text(monthLabel(m.month), color = c.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text(formatMoneyShort(m.total), color = c.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, style = Tabular)
        }
        androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().height(4.dp).background(c.border))
            androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth(if (m.total > 0) (m.everyday / m.total).toFloat().coerceIn(0f, 1f) else 0f).height(4.dp).background(c.text))
        }
        Text(
            "${plural(m.txnCount, "transaction")} · Everyday ${formatMoneyShort(m.everyday)}",
            color = c.muted,
            fontSize = 13.sp,
        )
        if (warnings.isNotEmpty() || m.verifiedAt != null) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(top = 6.dp),
            ) {
                if (m.verifiedAt != null) Badge("✓ Verified", BadgeTone.SUCCESS)
                for ((label, tone) in warnings) Badge("⚠ $label", tone)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonthListScreen(
    vm: AppViewModel,
    rules: CompiledRules,
    version: Int,
    actions: ImportActions,
    onOpenMonth: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSenders: () -> Unit,
    onOpenTimeline: () -> Unit,
    onOpenAllVendors: () -> Unit,
) {
    val c = LocalPalette.current
    var reloadTick by remember { mutableIntStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }
    val data by produceState<MonthListData?>(null, version, rules, reloadTick) {
        value = vm.read { db ->
            MonthListData(monthSummaries(db, rules), getState(db, StateKeys.FOLDER_NAME), getWatermark(db), guessedVendorCount(db))
        }
        refreshing = false
    }
    val months = data?.months
    val folderName = data?.folderName

    Scaffold(
        containerColor = c.bg,
        topBar = {
            TopAppBar(
                title = { Text("Spending", fontSize = 28.sp, fontWeight = FontWeight.SemiBold) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = c.bg, titleContentColor = c.text),
            )
        },
    ) { inner ->
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                refreshing = true
                reloadTick++
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(top = inner.calculateTopPadding()),
        ) {
            LazyColumn(
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = Space.lg, bottom = inner.calculateBottomPadding() + Space.xl),
                verticalArrangement = Arrangement.spacedBy(Space.sm),
                modifier = Modifier.fillMaxSize(),
            ) {
                item("header") {
                    Column(verticalArrangement = Arrangement.spacedBy(Space.md), modifier = Modifier.padding(bottom = Space.md)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                            AppButton(
                                if (folderName != null) "Refresh" else "Choose backup folder",
                                if (folderName != null) actions.refreshFromFolder else actions.chooseFolder,
                                Modifier.weight(1f),
                            )
                            AppButton("Import file", { actions.importFile(ImportMode.FILE) }, Modifier.weight(1f), ButtonKind.SECONDARY)
                        }
                        Text(
                            (if (folderName != null) "Folder: $folderName" else "No backup folder yet") +
                                (data?.watermark?.let { " · imported up to ${formatDateTime(it)}" } ?: ""),
                            color = c.muted,
                            fontSize = 12.sp,
                        )
                        if (!months.isNullOrEmpty()) {
                            val shape = RoundedCornerShape(Radius.lg)
                            val guessed = data?.guessedVendors ?: 0
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(Space.md),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(shape)
                                    .background(if (guessed > 0) c.warningBg else c.card)
                                    .border(0.5.dp, if (guessed > 0) c.warningBg else c.border, shape)
                                    .clickable(role = Role.Button, onClick = onOpenAllVendors)
                                    .padding(Space.lg),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("Vendors", color = c.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                    Text(
                                        if (guessed > 0) {
                                            "${plural(guessed, "vendor")} across all months still have a guessed category"
                                        } else {
                                            "Every vendor has a category. Review or change them."
                                        },
                                        color = if (guessed > 0) c.warning else c.muted,
                                        fontSize = 12.sp,
                                        modifier = Modifier.padding(top = 2.dp),
                                    )
                                }
                                Text("›", color = c.accent, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                if (months != null && months.isEmpty()) {
                    item("empty") {
                        SetupGuide(folderName, actions, onOpenSenders)
                    }
                }
                if (!months.isNullOrEmpty()) {
                    item("months") {
                        Column {
                            Text("Months", color = c.muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 10.dp))
                            Column(Modifier.clip(RoundedCornerShape(24.dp)).background(c.card)) {
                                months.forEachIndexed { index, m ->
                                    MonthRow(m) { onOpenMonth(m.month) }
                                    if (index < months.lastIndex) androidx.compose.material3.HorizontalDivider(color = c.border, thickness = 0.5.dp)
                                }
                            }
                        }
                    }
                }
                if (!months.isNullOrEmpty()) {
                    item("footer") {
                        Text(
                            "Totals include cash withdrawals, loan repayments and transfers out. All-time: " +
                                formatMoney(months.sumOf { it.total }),
                            color = c.muted,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = Space.md),
                        )
                    }
                }
            }
        }
    }
}


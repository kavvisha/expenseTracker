package com.kavvisha.smsexpensetracker.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import com.kavvisha.smsexpensetracker.core.CategorySource
import com.kavvisha.smsexpensetracker.core.Direction
import com.kavvisha.smsexpensetracker.core.FxMethod
import com.kavvisha.smsexpensetracker.core.TxnStatus
import com.kavvisha.smsexpensetracker.core.db.TxnRow
import com.kavvisha.smsexpensetracker.core.db.merchantTxnCount
import com.kavvisha.smsexpensetracker.core.db.transactionBySms
import com.kavvisha.smsexpensetracker.core.formatDateTime
import com.kavvisha.smsexpensetracker.core.formatDayMonth
import com.kavvisha.smsexpensetracker.core.formatMoney
import com.kavvisha.smsexpensetracker.core.formatNumber
import com.kavvisha.smsexpensetracker.core.monthLabel
import com.kavvisha.smsexpensetracker.core.rules.CompiledRules
import com.kavvisha.smsexpensetracker.ui.AppViewModel
import com.kavvisha.smsexpensetracker.ui.DialogState
import com.kavvisha.smsexpensetracker.ui.categoryName
import com.kavvisha.smsexpensetracker.ui.categorySourceLabel
import com.kavvisha.smsexpensetracker.ui.isNotCounted
import com.kavvisha.smsexpensetracker.ui.reasonLabel
import com.kavvisha.smsexpensetracker.ui.statusLabel
import com.kavvisha.smsexpensetracker.ui.theme.LocalPalette
import com.kavvisha.smsexpensetracker.ui.theme.Radius
import com.kavvisha.smsexpensetracker.ui.theme.Space
import com.kavvisha.smsexpensetracker.ui.theme.Tabular
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import kotlin.math.abs

private fun statusTone(status: TxnStatus) = when (status) {
    TxnStatus.COUNTED -> BadgeTone.ACCENT
    TxnStatus.EXCLUDED -> BadgeTone.WARNING
    TxnStatus.REFUND -> BadgeTone.SUCCESS
    TxnStatus.UNRECOGNISED -> BadgeTone.DANGER
}

private fun fxExplanation(row: TxnRow): String? {
    val t = row.txn
    val amountOrig = t.amountOrig
    if (t.currency == null || t.currency == "LKR" || amountOrig == null) return null
    val orig = "${t.currency} ${formatNumber(amountOrig)}"
    val lkr = formatMoney(abs(t.amountLkr ?: 0.0))
    if (t.fxMethod == FxMethod.BALANCE_DELTA) {
        return "$orig → $lkr, taken from the drop in Available Bal since the previous card alert (rate ${formatNumber(t.fxRate ?: 0.0, 2)})."
    }
    val rate = t.fxRate ?: return "$orig: no exchange rate available, so this amount is not in the totals."
    return "$orig × ${formatNumber(rate, 2)} = $lkr. Estimated with the median ${t.currency} rate around ${monthLabel(t.month)} because the balance change could not be used."
}

@Composable
private fun FieldRow(label: String, value: String) {
    val c = LocalPalette.current
    Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        Text(label, color = c.muted, fontSize = 13.sp, modifier = Modifier.width(104.dp))
        SelectionContainer(Modifier.weight(1f)) {
            Text(value, color = c.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
    }
}

/** Bottom sheet: the original SMS with highlighted fields, and category correction. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TxnSheet(row: TxnRow?, vm: AppViewModel, rules: CompiledRules, version: Int, onClose: () -> Unit) {
    if (row == null) return
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onClose, sheetState = state, containerColor = LocalPalette.current.card) {
        // Keyed so picker state starts fresh for every message.
        key(row.txn.smsId) {
            SheetBody(row, vm, rules, version, onClose)
        }
    }
}

@Composable
private fun SheetBody(row: TxnRow, vm: AppViewModel, rules: CompiledRules, version: Int, onClose: () -> Unit) {
    val c = LocalPalette.current
    val t = row.txn
    var picking by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val linked by produceState<TxnRow?>(null, t.linkedSmsId, version) {
        value = t.linkedSmsId?.let { id -> vm.read { transactionBySms(it, id) } }
    }

    val merchantKey = t.merchantKey
    val canCategorise = (t.status == TxnStatus.COUNTED || t.status == TxnStatus.REFUND) && merchantKey != null
    val ignored = isIgnored(row)
    val fx = fxExplanation(row)

    fun choose(categoryId: String) {
        if (merchantKey == null) return
        scope.launch {
            val n = vm.read { merchantTxnCount(it, merchantKey) }.coerceAtLeast(1)
            vm.showDialog(
                DialogState(
                    title = "Change category",
                    message = "Use “${categoryName(rules, categoryId)}” for ${if (n == 1) "this transaction" else "all $n transactions"} " +
                        "from ${t.merchant}? Future imports will use it too.",
                    confirmLabel = "Change",
                    dismissLabel = "Cancel",
                    onConfirm = { vm.setCategory(merchantKey, categoryId) { picking = false } },
                ),
            )
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Space.lg)
            .padding(bottom = Space.lg)
            .navigationBarsPadding(),
    ) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(Space.md), modifier = Modifier.padding(bottom = Space.md)) {
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        t.status == TxnStatus.UNRECOGNISED -> "Unrecognised message"
                        ignored -> reasonLabel(t.reason)
                        else -> t.merchant ?: "Transaction"
                    },
                    color = c.text,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                )
                if (t.amountOrig != null) {
                    Text(
                        primaryAmount(row),
                        color = if (t.status == TxnStatus.REFUND) c.positive else c.text,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        style = Tabular,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            Text(
                "✕",
                color = c.muted,
                fontSize = 20.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(role = Role.Button, onClickLabel = "Close", onClick = onClose)
                    .padding(8.dp),
            )
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
            Badge(statusLabel(t.status), statusTone(t.status))
            if (!t.reason.isNullOrEmpty()) Badge(reasonLabel(t.reason), BadgeTone.NEUTRAL)
            if (t.fxMethod == FxMethod.ESTIMATED) Badge("Estimated LKR", BadgeTone.WARNING)
        }

        if (fx != null) {
            Text(
                fx,
                color = if (t.fxMethod == FxMethod.ESTIMATED) c.warning else c.muted,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                modifier = Modifier.padding(top = Space.md),
            )
        }

        HorizontalDivider(thickness = 0.5.dp, color = c.border, modifier = Modifier.padding(top = Space.md))
        FieldRow("Date", formatDateTime(t.dateMs))
        t.account?.let { FieldRow("Account", it) }
        t.direction?.let { FieldRow("Direction", if (it == Direction.OUT) "Money out (debit)" else "Money in (credit)") }
        t.balanceAfter?.let { FieldRow("Balance after", formatMoney(it)) }
        FieldRow("Rule", t.ruleId ?: "none matched")
        if (t.status == TxnStatus.COUNTED || t.status == TxnStatus.REFUND) {
            FieldRow(
                "Category",
                categoryName(rules, t.category) + (t.categorySource?.let { " (${categorySourceLabel(it)})" } ?: "") +
                    if (isNotCounted(rules, t.category)) ". Not counted as spending." else "",
            )
        }

        if (creating && merchantKey != null) {
            // A category made here is for this vendor, so it is applied straight away.
            CategoryEditorDialog(
                vm = vm,
                existing = null,
                onSaved = { id ->
                    creating = false
                    vm.setCategory(merchantKey, id) { picking = false }
                },
                onDismiss = { creating = false },
            )
        }

        linked?.let { l ->
            val amount = l.txn.amountLkr?.let { " (${formatMoney(abs(it))})" } ?: ""
            Text(
                "${if (t.status == TxnStatus.REFUND) "Refund of" else "Repeats"} ${l.txn.merchant ?: "a message"} on ${formatDayMonth(l.txn.dateMs)}$amount.",
                color = c.muted,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                modifier = Modifier.padding(top = Space.sm),
            )
        }

        if (canCategorise) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.sm), modifier = Modifier.padding(top = Space.md)) {
                AppButton(if (picking) "Cancel" else "Change category", { picking = !picking }, Modifier.fillMaxWidth(), ButtonKind.SECONDARY)
                if (t.categorySource == CategorySource.USER && !picking) {
                    AppButton("Use automatic category", { vm.resetCategory(merchantKey) }, Modifier.fillMaxWidth(), ButtonKind.SECONDARY)
                }
                if (picking) {
                    val shape = RoundedCornerShape(Radius.md)
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .border(0.5.dp, c.border, shape),
                    ) {
                        for (cat in rules.categories) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { choose(cat.def.id) }
                                    .padding(vertical = 12.dp, horizontal = Space.md),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(cat.def.name, color = c.text)
                                    if (!cat.def.group.counts) Text("Not counted as spending", color = c.muted, fontSize = 12.sp)
                                }
                                if (cat.def.id == t.category) Text("✓", color = c.accent, fontWeight = FontWeight.Bold)
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = c.border)
                        }
                        Text(
                            "+ New category…",
                            color = c.accent,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Button) { creating = true }
                                .padding(vertical = 12.dp, horizontal = Space.md),
                        )
                    }
                }
            }
        }

        Text(
            "Original SMS from ${row.address} · ${formatDateTime(t.dateMs)}",
            color = c.muted,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = Space.xl, bottom = Space.sm),
        )
        HighlightedSms(row.body, t.matchSpans, ignored)
    }
}

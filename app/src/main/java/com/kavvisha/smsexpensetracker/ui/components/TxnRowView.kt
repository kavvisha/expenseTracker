package com.kavvisha.smsexpensetracker.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kavvisha.smsexpensetracker.core.Direction
import com.kavvisha.smsexpensetracker.core.FxMethod
import com.kavvisha.smsexpensetracker.core.TxnStatus
import com.kavvisha.smsexpensetracker.core.db.TxnRow
import com.kavvisha.smsexpensetracker.core.formatMoney
import com.kavvisha.smsexpensetracker.core.formatNumber
import com.kavvisha.smsexpensetracker.core.formatTime
import com.kavvisha.smsexpensetracker.core.rules.CompiledRules
import com.kavvisha.smsexpensetracker.ui.categoryName
import com.kavvisha.smsexpensetracker.ui.isNotCounted
import com.kavvisha.smsexpensetracker.ui.reasonLabel
import com.kavvisha.smsexpensetracker.ui.theme.LocalPalette
import com.kavvisha.smsexpensetracker.ui.theme.Palette
import com.kavvisha.smsexpensetracker.ui.theme.Space
import com.kavvisha.smsexpensetracker.ui.theme.Tabular
import kotlin.math.abs

fun primaryAmount(row: TxnRow): String {
    val t = row.txn
    val lkr = t.amountLkr
    if (lkr == null) {
        val orig = t.amountOrig
        return if (orig != null && t.currency != null) "${t.currency} ${formatNumber(orig)}" else ""
    }
    if (t.status == TxnStatus.EXCLUDED) return "${if (t.direction == Direction.IN) "+" else ""}${formatMoney(abs(lkr))}"
    return formatMoney(lkr)
}

fun foreignAmount(row: TxnRow): String? {
    val t = row.txn
    val orig = t.amountOrig
    if (t.currency == null || t.currency == "LKR" || orig == null) return null
    return "${t.currency} ${formatNumber(orig)}${if (t.fxMethod == FxMethod.ESTIMATED) " · estimated" else ""}"
}

private fun amountColor(row: TxnRow, c: Palette): Color = when (row.txn.status) {
    TxnStatus.REFUND -> c.positive
    TxnStatus.EXCLUDED -> c.muted
    else -> c.text
}

/** True for non-transaction bank SMS (OTP, promo, …): excluded without an amount. */
fun isIgnored(row: TxnRow) = row.txn.status == TxnStatus.EXCLUDED && row.txn.amountOrig == null

@Composable
fun TxnRowView(row: TxnRow, rules: CompiledRules, onClick: (TxnRow) -> Unit) {
    val c = LocalPalette.current
    val t = row.txn
    val unrecognised = t.status == TxnStatus.UNRECOGNISED
    val ignored = isIgnored(row)
    val notCounted = (t.status == TxnStatus.COUNTED || t.status == TxnStatus.REFUND) && isNotCounted(rules, t.category)
    val title = when {
        unrecognised -> "Unrecognised · ${row.address}"
        ignored -> "${reasonLabel(t.reason)} · ${row.address}"
        else -> t.merchant ?: t.account ?: row.address
    }
    val accountSuffix = t.account?.let { " · $it" } ?: ""
    val (subtitle, subtitleColor) = when {
        unrecognised || ignored -> row.body.replace(Regex("\\s+"), " ").trim() to c.muted
        t.status == TxnStatus.EXCLUDED -> "${reasonLabel(t.reason)}$accountSuffix" to c.warning
        else -> "${if (t.status == TxnStatus.REFUND) "Refund · " else ""}${categoryName(rules, t.category)}" +
            (if (notCounted) " · not counted" else "") + accountSuffix to c.muted
    }
    val foreign = foreignAmount(row)

    Column(Modifier.background(c.card)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.md),
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClickLabel = "Open the original SMS") { onClick(row) }
                .padding(vertical = Space.md, horizontal = Space.lg),
        ) {
            Text(formatTime(t.dateMs), color = c.muted, fontSize = 12.sp, style = Tabular, modifier = Modifier.width(40.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    color = if (unrecognised) c.danger else c.text,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle,
                    color = subtitleColor,
                    fontSize = 12.sp,
                    maxLines = if (unrecognised || ignored) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Column(horizontalAlignment = Alignment.End, modifier = Modifier.widthIn(max = 170.dp)) {
                Text(
                    primaryAmount(row),
                    color = if (notCounted) c.muted else amountColor(row, c),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = Tabular,
                    maxLines = 1,
                )
                if (foreign != null) {
                    Text(
                        foreign,
                        color = if (t.fxMethod == FxMethod.ESTIMATED) c.warning else c.muted,
                        fontSize = 11.sp,
                        maxLines = 1,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = c.border)
    }
}

package com.kavvisha.smsexpensetracker.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kavvisha.smsexpensetracker.core.db.TxnRow
import com.kavvisha.smsexpensetracker.core.db.vendorTransactions
import com.kavvisha.smsexpensetracker.core.formatDateTime
import com.kavvisha.smsexpensetracker.core.monthLabel
import com.kavvisha.smsexpensetracker.ui.AppViewModel
import com.kavvisha.smsexpensetracker.ui.theme.LocalPalette
import com.kavvisha.smsexpensetracker.ui.theme.Space

/**
 * The SMS behind a vendor, with the extracted fields highlighted, so the
 * user can see what the shop is before choosing its category.
 */
@Composable
fun VendorSms(
    vm: AppViewModel,
    merchantKey: String,
    /** null = the all-vendors list: show every month straight away. */
    month: String?,
    countThisMonth: Int,
    countAllMonths: Int,
    version: Int,
) {
    val c = LocalPalette.current
    var open by rememberSaveable(merchantKey) { mutableStateOf(false) }
    var allMonths by rememberSaveable(merchantKey) { mutableStateOf(false) }
    val rows by produceState<List<TxnRow>?>(null, merchantKey, month, allMonths, open, version) {
        value = if (open) vm.read { vendorTransactions(it, merchantKey, if (allMonths || month == null) null else month) } else null
    }

    Column(verticalArrangement = Arrangement.spacedBy(Space.sm), modifier = Modifier.padding(top = Space.sm)) {
        AppButton(
            when {
                open -> "Hide SMS"
                month == null -> "View SMS ($countAllMonths)"
                else -> "View SMS ($countThisMonth in ${monthLabel(month)})"
            },
            { open = !open },
            Modifier.fillMaxWidth(),
            ButtonKind.SECONDARY,
        )
        if (open) {
            if (month != null && countAllMonths > countThisMonth) {
                Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    Chip("This month", active = !allMonths) { allMonths = false }
                    Chip("All months ($countAllMonths)", active = allMonths) { allMonths = true }
                }
            }
            for (row in rows.orEmpty()) {
                val t = row.txn
                Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = Space.sm)) {
                    Text(
                        listOfNotNull(formatDateTime(t.dateMs), primaryAmount(row), t.account).joinToString(" · "),
                        color = c.text,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text("From ${row.address}", color = c.muted, fontSize = 12.sp)
                    HighlightedSms(row.body, t.matchSpans, ignored = false)
                }
            }
        }
    }
}

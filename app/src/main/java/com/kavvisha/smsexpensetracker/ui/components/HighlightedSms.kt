package com.kavvisha.smsexpensetracker.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kavvisha.smsexpensetracker.core.MatchSpans
import com.kavvisha.smsexpensetracker.core.Span
import com.kavvisha.smsexpensetracker.core.SpanField
import com.kavvisha.smsexpensetracker.ui.theme.LocalPalette

private val LEGEND = mapOf(
    SpanField.AMOUNT to "Amount",
    SpanField.MERCHANT to "Merchant / description",
    SpanField.BALANCE to "Balance",
    SpanField.ACCOUNT to "Account / card",
    SpanField.MATCH to "Matched ignore rule",
)

/**
 * The original SMS text with the regex-extracted fields highlighted, so the
 * user can check what the app read against what the bank sent.
 */
@Composable
fun HighlightedSms(body: String, spans: MatchSpans?, ignored: Boolean) {
    val c = LocalPalette.current
    val colors: Map<String, Color> = mapOf(
        SpanField.AMOUNT to c.hlAmount,
        SpanField.MERCHANT to c.hlMerchant,
        SpanField.BALANCE to c.hlBalance,
        SpanField.ACCOUNT to c.hlAccount,
        SpanField.MATCH to c.hlMatch,
    )
    val fields = if (ignored) listOf(SpanField.MATCH) else listOf(SpanField.AMOUNT, SpanField.MERCHANT, SpanField.BALANCE, SpanField.ACCOUNT)
    val marks: List<Pair<String, Span>> = fields
        .mapNotNull { f -> spans?.get(f)?.let { f to it } }
        .filter { (_, s) -> s.end > s.start && s.start >= 0 && s.end <= body.length }
        .sortedBy { it.second.start }

    val text = buildAnnotatedString {
        var cursor = 0
        for ((field, span) in marks) {
            if (span.start < cursor) continue // overlapping spans: keep the first
            if (span.start > cursor) append(body.substring(cursor, span.start))
            withStyle(SpanStyle(background = colors.getValue(field), fontWeight = FontWeight.Bold)) {
                append(body.substring(span.start, span.end))
            }
            cursor = span.end
        }
        if (cursor < body.length) append(body.substring(cursor))
    }

    val shape = RoundedCornerShape(10.dp)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SelectionContainer {
            Text(
                text = text,
                color = c.text,
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(c.bg)
                    .border(0.5.dp, c.border, shape)
                    .padding(12.dp),
            )
        }
        if (marks.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for ((field, _) in marks.distinctBy { it.first }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(12.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(colors.getValue(field)),
                        )
                        Text(LEGEND.getValue(field), color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(start = 6.dp))
                    }
                }
            }
        }
    }
}

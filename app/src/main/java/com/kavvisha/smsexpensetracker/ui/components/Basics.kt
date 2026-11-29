package com.kavvisha.smsexpensetracker.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kavvisha.smsexpensetracker.ui.theme.LocalPalette
import com.kavvisha.smsexpensetracker.ui.theme.Radius
import com.kavvisha.smsexpensetracker.ui.theme.Space

enum class ButtonKind { PRIMARY, SECONDARY, DANGER }

@Composable
fun AppButton(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.PRIMARY,
    enabled: Boolean = true,
) {
    val c = LocalPalette.current
    val bg = when (kind) {
        ButtonKind.PRIMARY -> c.text
        ButtonKind.DANGER -> c.dangerBg
        ButtonKind.SECONDARY -> c.chip
    }
    val fg = when (kind) {
        ButtonKind.PRIMARY -> c.bg
        ButtonKind.DANGER -> c.danger
        ButtonKind.SECONDARY -> c.text
    }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Text(
        text = title,
        color = fg,
        fontSize = 15.sp,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .alpha(if (!enabled) 0.5f else if (pressed) 0.8f else 1f)
            .clip(RoundedCornerShape(24.dp))
            .background(bg)
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 11.dp, horizontal = Space.lg),
    )
}

enum class BadgeTone { NEUTRAL, WARNING, DANGER, SUCCESS, ACCENT }

@Composable
fun Badge(label: String, tone: BadgeTone = BadgeTone.NEUTRAL) {
    val c = LocalPalette.current
    val (bg, fg) = when (tone) {
        BadgeTone.NEUTRAL -> c.chip to c.muted
        BadgeTone.WARNING -> c.warningBg to c.warning
        BadgeTone.DANGER -> c.dangerBg to c.danger
        BadgeTone.SUCCESS -> c.successBg to c.success
        BadgeTone.ACCENT -> c.chip to c.accent
    }
    Text(
        text = label,
        color = fg,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
fun Chip(label: String, active: Boolean, onClick: () -> Unit) {
    val c = LocalPalette.current
    Text(
        text = label,
        color = if (active) c.bg else c.text,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .widthIn(max = 260.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (active) c.text else c.chip)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    )
}

@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    verticalSpacing: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = LocalPalette.current
    val shape = RoundedCornerShape(Radius.lg)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.card)
            
            .padding(Space.lg),
        verticalArrangement = if (verticalSpacing) Arrangement.spacedBy(Space.md) else Arrangement.Top,
        content = content,
    )
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = LocalPalette.current.muted,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.sp,
        modifier = modifier.padding(top = Space.xl, bottom = Space.sm),
    )
}

data class SegmentOption<T>(val value: T, val label: String, val count: Int? = null)

/** Equal-width tabs with counts, e.g. Counted 120 | Excluded 9 … */
@Composable
fun <T> Segmented(options: List<SegmentOption<T>>, value: T, onChange: (T) -> Unit) {
    val c = LocalPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(c.chip)
            .padding(3.dp),
    ) {
        for (o in options) {
            val active = o.value == value
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(Radius.sm))
                    .background(if (active) c.card else c.chip)
                    .clickable(role = Role.Tab) { onChange(o.value) }
                    .padding(vertical = 7.dp),
            ) {
                Text(
                    o.label,
                    color = if (active) c.text else c.muted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (o.count != null) {
                    Text(
                        o.count.toString(),
                        color = if (active) c.accent else c.muted,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 1.dp),
                    )
                }
            }
        }
    }
}


package com.kavvisha.smsexpensetracker.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kavvisha.smsexpensetracker.core.rules.CompiledRules
import com.kavvisha.smsexpensetracker.ui.groupLabel
import com.kavvisha.smsexpensetracker.ui.theme.LocalPalette
import com.kavvisha.smsexpensetracker.ui.theme.Space

/** Pick a category for a vendor. The choice is saved for every month and future imports. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryPickerSheet(
    rules: CompiledRules,
    title: String,
    subtitle: String,
    current: String?,
    onPick: (String) -> Unit,
    onUseAutomatic: (() -> Unit)?,
    onDismiss: () -> Unit,
    details: (@Composable () -> Unit)? = null,
    onNewCategory: (() -> Unit)? = null,
) {
    val c = LocalPalette.current
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = c.card) {
        LazyColumn(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
        ) {
            item("head") {
                Column(Modifier.padding(horizontal = Space.lg).padding(bottom = Space.md), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, color = c.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                    Text(subtitle, color = c.muted, fontSize = 13.sp, lineHeight = 19.sp)
                    details?.invoke()
                    if (onUseAutomatic != null) {
                        AppButton(
                            "Use automatic category",
                            onUseAutomatic,
                            Modifier
                                .fillMaxWidth()
                                .padding(top = Space.sm),
                            ButtonKind.SECONDARY,
                        )
                    }
                }
            }
            for ((group, cats) in rules.categories.groupBy { it.def.group }.toSortedMap(compareBy { it.ordinal })) {
                item("group-${group.id}") {
                    Text(
                        groupLabel(group).uppercase(),
                        color = c.muted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp,
                        modifier = Modifier.padding(start = Space.lg, end = Space.lg, top = Space.md, bottom = 4.dp),
                    )
                }
                items(cats, key = { it.def.id }) { cat ->
                    val selected = cat.def.id == current
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Button) { onPick(cat.def.id) }
                                .padding(vertical = 13.dp, horizontal = Space.lg),
                        ) {
                            Text(
                                cat.def.name,
                                color = if (selected) c.accent else c.text,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.weight(1f),
                            )
                            if (selected) Text("✓", color = c.accent, fontWeight = FontWeight.Bold)
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = c.border, modifier = Modifier.padding(horizontal = Space.lg))
                    }
                }
            }
            if (onNewCategory != null) {
                item("new") {
                    Text(
                        "+ New category…",
                        color = c.accent,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button, onClick = onNewCategory)
                            .padding(vertical = 14.dp, horizontal = Space.lg),
                    )
                }
            }
            item("bottom") { Column(Modifier.padding(bottom = Space.lg)) {} }
        }
    }
}

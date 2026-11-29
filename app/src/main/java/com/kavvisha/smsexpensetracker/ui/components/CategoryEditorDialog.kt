package com.kavvisha.smsexpensetracker.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kavvisha.smsexpensetracker.core.CategoryGroup
import com.kavvisha.smsexpensetracker.core.db.UserCategory
import com.kavvisha.smsexpensetracker.ui.AppViewModel
import com.kavvisha.smsexpensetracker.ui.groupDescription
import com.kavvisha.smsexpensetracker.ui.groupLabel
import com.kavvisha.smsexpensetracker.ui.theme.LocalPalette
import com.kavvisha.smsexpensetracker.ui.theme.Radius
import com.kavvisha.smsexpensetracker.ui.theme.Space
import kotlinx.coroutines.launch

/**
 * Add a category (existing == null) or edit one of the user's own.
 * onSaved gets the category id, so a picker can assign it straight away.
 */
@Composable
fun CategoryEditorDialog(
    vm: AppViewModel,
    existing: UserCategory?,
    onSaved: (String) -> Unit,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    val c = LocalPalette.current
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf(existing?.name ?: "") }
    var group by rememberSaveable { mutableStateOf(existing?.group ?: CategoryGroup.EVERYDAY) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var saving by rememberSaveable { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "New category" else "Edit category") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        error = null
                    },
                    singleLine = true,
                    label = { Text("Name") },
                    isError = error != null,
                    supportingText = error?.let { e -> { Text(e) } },
                    shape = RoundedCornerShape(Radius.md),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = c.card,
                        unfocusedContainerColor = c.card,
                        focusedBorderColor = c.accent,
                        unfocusedBorderColor = c.border,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("How it counts", color = c.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                for (g in CategoryGroup.entries) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(Radius.sm))
                            .clickable(role = Role.RadioButton) { group = g },
                    ) {
                        RadioButton(
                            selected = group == g,
                            onClick = { group = g },
                            colors = RadioButtonDefaults.colors(selectedColor = c.accent),
                        )
                        Column(Modifier.padding(vertical = 4.dp)) {
                            Text(groupLabel(g), color = c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text(groupDescription(g), color = c.muted, fontSize = 12.sp, lineHeight = 16.sp)
                        }
                    }
                }
                if (onDelete != null) {
                    Text(
                        "Delete this category",
                        color = c.danger,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .padding(top = Space.sm)
                            .clip(RoundedCornerShape(Radius.sm))
                            .clickable(role = Role.Button, onClick = onDelete)
                            .padding(vertical = 6.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && !saving,
                onClick = {
                    saving = true
                    scope.launch {
                        val result = vm.saveCategory(existing?.id, name, group)
                        saving = false
                        result.fold(onSuccess = { onSaved(it) }, onFailure = { error = it.message })
                    }
                },
            ) { Text(if (existing == null) "Add" else "Save", color = c.accent, fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = c.muted) } },
        containerColor = c.card,
        titleContentColor = c.text,
        textContentColor = c.text,
    )
}

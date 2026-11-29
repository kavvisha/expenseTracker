package com.kavvisha.smsexpensetracker.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.kavvisha.smsexpensetracker.core.CategorySource
import com.kavvisha.smsexpensetracker.core.db.VendorSummary
import com.kavvisha.smsexpensetracker.core.db.vendorSummaries
import com.kavvisha.smsexpensetracker.core.formatMoney
import com.kavvisha.smsexpensetracker.core.monthLabel
import com.kavvisha.smsexpensetracker.core.rules.CompiledRules
import com.kavvisha.smsexpensetracker.ui.AppViewModel
import com.kavvisha.smsexpensetracker.ui.categoryName
import com.kavvisha.smsexpensetracker.ui.components.AppButton
import com.kavvisha.smsexpensetracker.ui.components.ButtonKind
import com.kavvisha.smsexpensetracker.ui.components.CategoryEditorDialog
import com.kavvisha.smsexpensetracker.ui.components.CategoryPickerSheet
import com.kavvisha.smsexpensetracker.ui.components.SegmentOption
import com.kavvisha.smsexpensetracker.ui.components.VendorSms
import com.kavvisha.smsexpensetracker.ui.components.Segmented
import com.kavvisha.smsexpensetracker.ui.plural
import com.kavvisha.smsexpensetracker.ui.theme.LocalPalette
import com.kavvisha.smsexpensetracker.ui.theme.Radius
import com.kavvisha.smsexpensetracker.ui.theme.Space
import com.kavvisha.smsexpensetracker.ui.theme.Tabular
import kotlinx.coroutines.launch

private const val TODO = "todo"
private const val ALL = "all"

@Composable
private fun VendorRow(v: VendorSummary, rules: CompiledRules, inMonth: Boolean, onClick: () -> Unit) {
    val c = LocalPalette.current
    val (tag, tagColor, tagBg) = when {
        v.needsCategory -> Triple("Guessed", c.warning, c.warningBg)
        v.source == CategorySource.USER -> Triple("Your choice", c.success, c.successBg)
        else -> Triple("Auto", c.muted, c.chip)
    }
    Column(Modifier.background(c.card)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.md),
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClickLabel = "Choose a category", onClick = onClick)
                .padding(vertical = Space.md, horizontal = Space.lg),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(v.merchant, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        tag,
                        color = tagColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(tagBg)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                    Text(
                        categoryName(rules, v.category),
                        color = if (v.needsCategory) c.warning else c.muted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(plural(v.txnCount, "transaction") + if (inMonth) " this month" else " in all months", color = c.muted, fontSize = 12.sp)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(formatMoney(v.total, "LKR", 0), color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, style = Tabular)
                Text("Change ›", color = c.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 2.dp))
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = c.border)
    }
}

/**
 * Every vendor paid in the month, with the category the app gave it. Vendors
 * the SMS gave no clue about ("Guessed") come first. A category chosen here
 * is saved for that vendor in every month and in future imports.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VendorsScreen(vm: AppViewModel, rules: CompiledRules, version: Int, month: String?, onBack: () -> Unit) {
    val c = LocalPalette.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var tabChoice by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var editingKey by rememberSaveable { mutableStateOf<String?>(null) }
    /** Vendor waiting for a brand-new category from the editor. */
    var newCategoryFor by rememberSaveable { mutableStateOf<String?>(null) }

    val vendors by produceState<List<VendorSummary>?>(null, version, month) {
        value = vm.read { vendorSummaries(it, month) }
    }
    val all = vendors.orEmpty()
    val toDo = all.count { it.needsCategory }
    // Start on "To categorise" when there is something to do; the user's choice wins after that.
    val tab = tabChoice ?: if (toDo > 0) TODO else ALL
    val shown = all.filter { v ->
        (tab == ALL || v.needsCategory) &&
            (query.isBlank() || v.merchant.contains(query.trim(), ignoreCase = true) ||
                categoryName(rules, v.category).contains(query.trim(), ignoreCase = true))
    }

    Scaffold(
        containerColor = c.bg,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(if (month == null) "Vendors" else "Vendors · ${monthLabel(month)}", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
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
            item("intro") {
                Column(
                    verticalArrangement = Arrangement.spacedBy(Space.md),
                    modifier = Modifier.padding(start = Space.lg, end = Space.lg, top = Space.lg, bottom = Space.md),
                ) {
                    Text(
                        "Many bank SMS name only the shop, so the app guesses a category for vendors it does not know. " +
                            "Pick a category once: it is saved for that vendor in every month and in future imports, and the totals recalculate.",
                        color = c.muted,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                    )
                    Segmented(
                        options = listOf(
                            SegmentOption(TODO, "To categorise", toDo),
                            SegmentOption(ALL, "All vendors", all.size),
                        ),
                        value = tab,
                        onChange = { tabChoice = it },
                    )
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        placeholder = { Text("Search vendors or categories") },
                        shape = RoundedCornerShape(Radius.md),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = c.card,
                            unfocusedContainerColor = c.card,
                            focusedBorderColor = c.accent,
                            unfocusedBorderColor = c.border,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            if (vendors != null && shown.isEmpty()) {
                item("empty") {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Space.md),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(Space.xl),
                    ) {
                        Text(
                            when {
                                query.isNotBlank() -> "No vendor matches “${query.trim()}”."
                                tab == TODO -> if (month == null) "✓ Every vendor has a category." else "✓ Every vendor this month has a category."
                                else -> if (month == null) "No spending yet." else "No spending this month."
                            },
                            color = c.muted,
                            textAlign = TextAlign.Center,
                        )
                        if (tab == TODO && query.isBlank() && all.isNotEmpty()) {
                            AppButton("Show all vendors", { tabChoice = ALL }, kind = ButtonKind.SECONDARY)
                        }
                    }
                }
            }

            items(shown, key = { it.merchantKey }) { v ->
                VendorRow(v, rules, inMonth = month != null) { editingKey = v.merchantKey }
            }
        }
    }

    val editing = editingKey?.let { key -> all.firstOrNull { it.merchantKey == key } }
    if (editing != null) {
        val others = editing.allMonthsCount - editing.txnCount
        CategoryPickerSheet(
            rules = rules,
            title = editing.merchant,
            subtitle = "Applies to ${plural(editing.allMonthsCount, "transaction")}" +
                (if (others > 0) " (${others} in other months)" else "") +
                " and to future imports from this vendor.",
            current = editing.category.takeIf { !editing.needsCategory },
            onPick = { categoryId ->
                editingKey = null
                scope.launch {
                    vm.assignCategory(editing.merchantKey, categoryId)
                    snackbar.showSnackbar("${editing.merchant} → ${categoryName(rules, categoryId)}. Saved for all months.")
                }
            },
            onUseAutomatic = if (editing.source == CategorySource.USER) {
                {
                    editingKey = null
                    vm.resetCategory(editing.merchantKey)
                }
            } else {
                null
            },
            onDismiss = { editingKey = null },
            details = {
                VendorSms(vm, editing.merchantKey, month, editing.txnCount, editing.allMonthsCount, version)
            },
            onNewCategory = {
                newCategoryFor = editing.merchantKey
                editingKey = null
            },
        )
    }

    newCategoryFor?.let { key ->
        val vendorName = all.firstOrNull { it.merchantKey == key }?.merchant ?: key
        CategoryEditorDialog(
            vm = vm,
            existing = null,
            onSaved = { id ->
                newCategoryFor = null
                scope.launch {
                    vm.assignCategory(key, id)
                    val name = vm.rules.value?.rules?.let { categoryName(it, id) } ?: id
                    snackbar.showSnackbar("$vendorName → $name. Saved for all months.")
                }
            },
            onDismiss = { newCategoryFor = null },
        )
    }
}

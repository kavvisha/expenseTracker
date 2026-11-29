package com.kavvisha.smsexpensetracker.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.kavvisha.smsexpensetracker.core.DEVELOPER_NAME
import com.kavvisha.smsexpensetracker.ui.components.BugReportDialog
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kavvisha.smsexpensetracker.core.db.DataStats
import com.kavvisha.smsexpensetracker.core.db.ImportLogRow
import com.kavvisha.smsexpensetracker.core.db.ImportMode
import com.kavvisha.smsexpensetracker.core.db.MerchantMapping
import com.kavvisha.smsexpensetracker.core.db.SenderInfo
import com.kavvisha.smsexpensetracker.core.db.UserCategory
import com.kavvisha.smsexpensetracker.core.db.userCategories
import com.kavvisha.smsexpensetracker.core.db.vendorsPerCategory
import com.kavvisha.smsexpensetracker.ui.components.CategoryEditorDialog
import com.kavvisha.smsexpensetracker.ui.groupLabel
import androidx.compose.runtime.remember
import com.kavvisha.smsexpensetracker.core.db.senderOverview
import com.kavvisha.smsexpensetracker.core.db.StateKeys
import com.kavvisha.smsexpensetracker.core.db.dataStats
import com.kavvisha.smsexpensetracker.core.db.getState
import com.kavvisha.smsexpensetracker.core.db.getWatermark
import com.kavvisha.smsexpensetracker.core.db.merchantMappings
import com.kavvisha.smsexpensetracker.core.db.recentImports
import com.kavvisha.smsexpensetracker.core.formatDateTime
import com.kavvisha.smsexpensetracker.core.formatNumber
import com.kavvisha.smsexpensetracker.ui.AppViewModel
import com.kavvisha.smsexpensetracker.ui.DialogState
import com.kavvisha.smsexpensetracker.ui.ImportActions
import com.kavvisha.smsexpensetracker.ui.RulesState
import com.kavvisha.smsexpensetracker.ui.categoryName
import com.kavvisha.smsexpensetracker.ui.components.AppButton
import com.kavvisha.smsexpensetracker.ui.components.AppCard
import com.kavvisha.smsexpensetracker.ui.components.ButtonKind
import com.kavvisha.smsexpensetracker.ui.components.SectionTitle
import com.kavvisha.smsexpensetracker.ui.plural
import com.kavvisha.smsexpensetracker.ui.theme.LocalPalette
import com.kavvisha.smsexpensetracker.ui.theme.Radius
import com.kavvisha.smsexpensetracker.ui.theme.Space

private class SettingsData(
    val folderName: String?,
    val lastRefresh: Long?,
    val watermark: Long?,
    val stats: DataStats,
    val imports: List<ImportLogRow>,
    val mappings: List<MerchantMapping>,
    val senders: List<SenderInfo>,
    val categories: List<UserCategory>,
    val vendorsPerCategory: Map<String, Int>,
)

@Composable
private fun Help(text: String, color: androidx.compose.ui.graphics.Color = LocalPalette.current.muted) {
    Text(text, color = color, fontSize = 13.sp, lineHeight = 19.sp)
}

@Composable
private fun ListRow(title: String, subtitle: String, subtitleColor: androidx.compose.ui.graphics.Color, action: (@Composable () -> Unit)? = null) {
    val c = LocalPalette.current
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.md),
            modifier = Modifier.padding(vertical = 10.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, color = c.text, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, color = subtitleColor, fontSize = 12.sp)
            }
            action?.invoke()
        }
        HorizontalDivider(thickness = 0.5.dp, color = c.border)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    vm: AppViewModel,
    rulesState: RulesState,
    version: Int,
    actions: ImportActions,
    onBack: () -> Unit,
    onOpenSenders: () -> Unit,
) {
    val c = LocalPalette.current
    val rules = rulesState.rules
    val data by produceState<SettingsData?>(null, version, rules) {
        value = vm.read { db ->
            SettingsData(
                folderName = getState(db, StateKeys.FOLDER_NAME),
                lastRefresh = getState(db, StateKeys.LAST_REFRESH_AT)?.toLongOrNull(),
                watermark = getWatermark(db),
                stats = dataStats(db),
                imports = recentImports(db),
                mappings = merchantMappings(db),
                senders = senderOverview(db, rules),
                categories = userCategories(db),
                vendorsPerCategory = vendorsPerCategory(db),
            )
        }
    }
    val folderName = data?.folderName
    val watermark = data?.watermark
    var reportingBug by rememberSaveable { mutableStateOf(false) }
    var addingCategory by rememberSaveable { mutableStateOf(false) }
    var editingCategory by remember { mutableStateOf<UserCategory?>(null) }

    Scaffold(
        containerColor = c.bg,
        topBar = {
            TopAppBar(
                title = { Text("Settings", fontSize = 28.sp, fontWeight = FontWeight.SemiBold) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = c.bg, titleContentColor = c.text, navigationIconContentColor = c.text,
                ),
            )
        },
    ) { inner ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = inner.calculateTopPadding())
                .verticalScroll(rememberScrollState())
                .padding(start = Space.lg, end = Space.lg, bottom = inner.calculateBottomPadding() + Space.xl),
        ) {
            SectionTitle("Backup folder (Refresh)")
            AppCard(verticalSpacing = true) {
                Text(folderName ?: "Not chosen", color = c.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Help(
                    "Choose the same folder you set as the backup path in Super Backup. Refresh reads the newest SMS backup (.xml) there " +
                        "and adds only messages newer than the last import (with a one-day overlap)." +
                        (data?.lastRefresh?.let { " Last refresh ${formatDateTime(it)}." } ?: ""),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    AppButton(
                        if (folderName != null) "Change folder" else "Choose folder",
                        actions.chooseFolder,
                        Modifier.weight(1f),
                        ButtonKind.SECONDARY,
                    )
                    AppButton("Refresh now", actions.refreshFromFolder, Modifier.weight(1f))
                }
                if (folderName != null) {
                    AppButton("Forget folder", { vm.forgetFolder() }, Modifier.fillMaxWidth(), ButtonKind.SECONDARY)
                }
            }

            SectionTitle("SMS senders")
            AppCard(verticalSpacing = true) {
                val senders = data?.senders.orEmpty()
                val on = senders.count { it.enabled }
                val off = senders.size - on
                Text(
                    "${plural(on, "sender")} read as bank alerts" + if (off > 0) " · $off switched off" else "",
                    color = c.text,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
                Help(
                    senders.filter { it.enabled }.joinToString(", ") { it.address }.ifEmpty { "None: no SMS will be read." } +
                        ". Switch off senders that send promotions or are not your banks, or add the name your bank texts under.",
                )
                AppButton("Choose SMS senders", onOpenSenders, Modifier.fillMaxWidth(), ButtonKind.SECONDARY)
            }

            SectionTitle("Import a file")
            AppCard(verticalSpacing = true) {
                Help(
                    if (watermark != null) {
                        "Imported up to ${formatDateTime(watermark)}. A normal import skips messages more than a day older than that; " +
                            "a full import reads everything (useful for backfilling an older backup)."
                    } else {
                        "Nothing imported yet."
                    },
                )
                AppButton("Import backup file…", { actions.importFile(ImportMode.FILE) }, Modifier.fillMaxWidth())
                AppButton("Full import (ignore watermark)…", { actions.importFile(ImportMode.FULL) }, Modifier.fillMaxWidth(), ButtonKind.SECONDARY)
            }

            SectionTitle("Parsing rules")
            AppCard(verticalSpacing = true) {
                Text(
                    "${if (rulesState.overridden) "Custom rules file" else "Built-in rules"} · version ${rules.source.version}",
                    color = c.text,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
                Help(
                    "${rules.banks.size} banks, ${rules.rulesById.size} message rules, ${rules.categories.size} categories. Load a JSON " +
                        "file with the same structure as the bundled rules.json to add a bank or fix a changed template without a new app build.",
                )
                rulesState.error?.let { Help("Saved custom rules are invalid and were ignored: $it", c.danger) }
                Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    AppButton("Load rules JSON…", actions.loadRulesFile, Modifier.weight(1f), ButtonKind.SECONDARY)
                    if (rulesState.overridden) {
                        AppButton("Use built-in", { vm.resetRules() }, Modifier.weight(1f), ButtonKind.SECONDARY)
                    }
                }
                AppButton("Rebuild all transactions", { vm.rebuildNow() }, Modifier.fillMaxWidth(), ButtonKind.SECONDARY)
            }

            SectionTitle("Categories")
            AppCard(verticalSpacing = true) {
                val own = data?.categories.orEmpty()
                Help(
                    "${rules.categories.size - own.size} built-in categories" +
                        (if (own.isNotEmpty()) " and ${own.size} of yours" else "") +
                        ". Categories under “Not counted as spending”, like Credit card payment, are shown but left out of every " +
                        "total, so paying off a card doesn't count its purchases twice.",
                )
                Column {
                    for (cat in own) {
                        val used = data?.vendorsPerCategory?.get(cat.id) ?: 0
                        ListRow(cat.name, "${groupLabel(cat.group)} · ${plural(used, "vendor")}", c.muted) {
                            Text(
                                "Edit",
                                color = c.accent,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(Radius.sm))
                                    .clickable(role = Role.Button) { editingCategory = cat }
                                    .padding(6.dp),
                            )
                        }
                    }
                }
                AppButton("Add a category", { addingCategory = true }, Modifier.fillMaxWidth(), ButtonKind.SECONDARY)
            }

            SectionTitle("Your category corrections")
            AppCard {
                val mappings = data?.mappings.orEmpty()
                if (mappings.isEmpty()) {
                    Help("None yet. Open any transaction and change its category; the choice applies to every transaction from that merchant.")
                }
                for (m in mappings) {
                    ListRow(m.merchant, "${categoryName(rules, m.category)} · ${plural(m.txns, "transaction")}", c.muted) {
                        Text(
                            "Remove",
                            color = c.danger,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(Radius.sm))
                                .clickable(role = Role.Button) { vm.resetCategory(m.merchant) }
                                .padding(6.dp),
                        )
                    }
                }
            }

            SectionTitle("Recent imports")
            AppCard {
                val imports = data?.imports.orEmpty()
                if (imports.isEmpty()) Help("No imports yet.")
                for (i in imports) {
                    val detail = i.error?.let { "failed: $it" }
                        ?: ("${formatNumber(i.newSms)} new of ${formatNumber(i.bankSms)} bank SMS" +
                            if (i.skippedOld > 0) ", ${formatNumber(i.skippedOld)} skipped (old)" else "")
                    ListRow(
                        "${i.fileName ?: "Backup"} · ${i.source}",
                        "${formatDateTime(i.startedAt)} · $detail",
                        if (i.error != null) c.danger else c.muted,
                    )
                }
            }

            SectionTitle("Data on this phone")
            AppCard(verticalSpacing = true) {
                data?.stats?.let { s ->
                    val range = if (s.oldestMs != null && s.newestMs != null) {
                        "\n${formatDateTime(s.oldestMs!!)} – ${formatDateTime(s.newestMs!!)}"
                    } else {
                        ""
                    }
                    Help("${formatNumber(s.sms)} bank SMS stored · ${plural(s.months, "month")} · ${plural(s.mappings, "category correction")}$range")
                }
                Help(
                    "Everything is processed and stored on this device. The app has no server, never uploads messages, and does not " +
                        "ask for SMS permission: it only reads the backup files you choose. Messages from senders you have not chosen are " +
                        "skipped and never stored. The internet is used only to send a bug report you write and confirm.",
                )
                AppButton(
                    "Delete all data",
                    {
                        vm.showDialog(
                            DialogState(
                                title = "Delete all data?",
                                message = "Removes every stored SMS, transaction, category correction and verified flag from this phone.",
                                confirmLabel = "Delete",
                                dismissLabel = "Cancel",
                                destructive = true,
                                onConfirm = { vm.deleteEverything() },
                            ),
                        )
                    },
                    Modifier.fillMaxWidth(),
                    ButtonKind.DANGER,
                )
            }

            SectionTitle("About")
            AppCard(verticalSpacing = true) {
                Column {
                    Text("SMS Expense Tracker", color = c.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text("Version ${vm.appVersion}", color = c.muted, fontSize = 12.sp)
                }
                Column {
                    Text("Developed by", color = c.muted, fontSize = 12.sp)
                    Text(DEVELOPER_NAME, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                Help(
                    if (vm.canSendIssues) {
                        "Found a problem? Report it here: you see exactly what will be sent, and it becomes an issue on the app's GitHub " +
                            "page. No SMS, amounts or accounts are included."
                    } else {
                        "Found a problem? Report it as a GitHub issue: the app fills in the details, the page opens in your browser, " +
                            "and you submit it there."
                    },
                )
                AppButton("Report a bug", { reportingBug = true }, Modifier.fillMaxWidth(), ButtonKind.SECONDARY)
            }
        }
    }

    if (reportingBug) BugReportDialog(vm) { reportingBug = false }

    if (addingCategory) {
        CategoryEditorDialog(vm, existing = null, onSaved = { addingCategory = false }, onDismiss = { addingCategory = false })
    }
    editingCategory?.let { cat ->
        CategoryEditorDialog(
            vm = vm,
            existing = cat,
            onSaved = { editingCategory = null },
            onDismiss = { editingCategory = null },
            onDelete = {
                editingCategory = null
                val used = data?.vendorsPerCategory?.get(cat.id) ?: 0
                vm.showDialog(
                    DialogState(
                        title = "Delete “${cat.name}”?",
                        message = if (used > 0) {
                            "Its ${plural(used, "vendor")} go back to their automatic categories."
                        } else {
                            "No vendors use it."
                        },
                        confirmLabel = "Delete",
                        dismissLabel = "Cancel",
                        destructive = true,
                        onConfirm = { vm.deleteCategory(cat.id) },
                    ),
                )
            },
        )
    }
}

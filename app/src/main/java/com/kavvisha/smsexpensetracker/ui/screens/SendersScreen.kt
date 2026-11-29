package com.kavvisha.smsexpensetracker.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kavvisha.smsexpensetracker.core.db.SeenSender
import com.kavvisha.smsexpensetracker.core.db.SenderInfo
import com.kavvisha.smsexpensetracker.core.db.StateKeys
import com.kavvisha.smsexpensetracker.core.db.getState
import com.kavvisha.smsexpensetracker.core.db.senderOverview
import com.kavvisha.smsexpensetracker.core.formatDateTime
import com.kavvisha.smsexpensetracker.core.formatNumber
import com.kavvisha.smsexpensetracker.core.rules.CompiledRules
import com.kavvisha.smsexpensetracker.core.rules.normaliseSender
import com.kavvisha.smsexpensetracker.ui.AppViewModel
import com.kavvisha.smsexpensetracker.ui.components.AppButton
import com.kavvisha.smsexpensetracker.ui.components.AppCard
import com.kavvisha.smsexpensetracker.ui.components.ButtonKind
import com.kavvisha.smsexpensetracker.ui.components.SectionTitle
import com.kavvisha.smsexpensetracker.ui.plural
import com.kavvisha.smsexpensetracker.ui.theme.LocalPalette
import com.kavvisha.smsexpensetracker.ui.theme.Radius
import com.kavvisha.smsexpensetracker.ui.theme.Space
import kotlinx.coroutines.launch

private class SendersData(val senders: List<SenderInfo>, val hasFolder: Boolean)

@Composable
private fun SenderRow(s: SenderInfo, onToggle: (Boolean) -> Unit, onRemove: (() -> Unit)?) {
    val c = LocalPalette.current
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.md),
            modifier = Modifier.padding(vertical = 10.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(s.address, color = if (s.enabled) c.text else c.muted, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(
                        s.bank?.name ?: "No bank chosen",
                        if (s.builtin) null else "added by you",
                        "${formatNumber(s.stored)} SMS stored",
                    ).joinToString(" · "),
                    color = c.muted,
                    fontSize = 12.sp,
                )
                if (onRemove != null) {
                    Text(
                        "Remove",
                        color = c.danger,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .clip(RoundedCornerShape(Radius.sm))
                            .clickable(role = Role.Button, onClick = onRemove)
                            .padding(vertical = 2.dp),
                    )
                }
            }
            Switch(
                checked = s.enabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedTrackColor = c.accent,
                    checkedThumbColor = c.card,
                    uncheckedTrackColor = c.chip,
                    uncheckedThumbColor = c.muted,
                    uncheckedBorderColor = c.muted,
                ),
                modifier = Modifier.semantics { contentDescription = "Read SMS from ${s.address}" },
            )
        }
        HorizontalDivider(thickness = 0.5.dp, color = c.border)
    }
}

@Composable
private fun SeenSenderRow(s: SeenSender, inUse: Boolean, onAdd: () -> Unit) {
    val c = LocalPalette.current
    Column(Modifier.background(c.card)) {
        Row(
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(Space.md),
            modifier = Modifier.padding(vertical = Space.md, horizontal = Space.lg),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(s.address, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${plural(s.messages, "message")} · latest ${formatDateTime(s.lastMs)}", color = c.muted, fontSize = 12.sp)
                Text(
                    s.lastBody.replace(Regex("\\s+"), " ").trim(),
                    color = c.muted,
                    fontSize = 12.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            if (inUse) {
                Text(
                    "In use",
                    color = c.success,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(c.successBg)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            } else {
                Text(
                    "Add",
                    color = c.accent,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(Radius.sm))
                        .clickable(role = Role.Button, onClick = onAdd)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = c.border)
    }
}

/**
 * Which SMS senders are read as bank alerts. Turning one off stops its
 * promotions or unrelated texts from being counted; adding one lets a bank
 * that texts under another name be read with that bank's message formats.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SendersScreen(vm: AppViewModel, rules: CompiledRules, version: Int, onBack: () -> Unit) {
    val c = LocalPalette.current
    val scope = rememberCoroutineScope()
    var scan by remember { mutableStateOf<AppViewModel.SenderScan?>(null) }
    val addedThisVisit = remember { mutableStateListOf<String>() }
    var adding by remember { mutableStateOf<SeenSender?>(null) }

    val data by produceState<SendersData?>(null, version, rules) {
        value = vm.read { db -> SendersData(senderOverview(db, rules), getState(db, StateKeys.FOLDER_URI) != null) }
    }
    val senders = data?.senders.orEmpty()
    val inUseKeys = senders.filter { it.enabled }.map { it.key }.toSet()

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                vm.scanFile(uri)?.let {
                    scan = it
                    addedThisVisit.clear()
                }
            }
        }
    }

    Scaffold(
        containerColor = c.bg,
        topBar = {
            TopAppBar(
                title = { Text("SMS senders", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = c.card, titleContentColor = c.text, navigationIconContentColor = c.text,
                ),
            )
        },
    ) { inner ->
        LazyColumn(
            contentPadding = PaddingValues(top = inner.calculateTopPadding(), bottom = inner.calculateBottomPadding() + Space.xl),
            modifier = Modifier.fillMaxSize(),
        ) {
            item("intro") {
                Column(Modifier.padding(horizontal = Space.lg)) {
                    Text(
                        "Only SMS from the senders switched on below are read as bank alerts. Switch off a sender whose texts are not your " +
                            "bank alerts (for example promotions, or a bank you have no account with) so they are never counted as expenses.",
                        color = c.muted,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        modifier = Modifier.padding(top = Space.lg),
                    )
                    SectionTitle("Senders read as bank alerts")
                    AppCard {
                        for (s in senders) {
                            SenderRow(
                                s,
                                onToggle = { on ->
                                    if (s.builtin && on) vm.forgetSender(s.address) else vm.setSender(s.address, s.bank?.id, on)
                                },
                                onRemove = if (s.builtin) null else ({ vm.forgetSender(s.address) }),
                            )
                        }
                        Text(
                            "A sender that is off is skipped on import and hidden from your months. Switching it back on shows the messages " +
                                "already stored; use Full import in Settings to read its older messages again.",
                            color = c.muted,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            modifier = Modifier.padding(top = Space.md),
                        )
                    }

                    SectionTitle("Add a sender from your backup")
                    AppCard(verticalSpacing = true) {
                        Text(
                            "If your bank texts under a name that is not listed (or a new name), find it in a backup and choose which bank's " +
                                "message formats it uses. The backup is read in memory only; senders you do not add are never stored.",
                            color = c.muted,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                        )
                        if (data?.hasFolder == true) {
                            AppButton(
                                "Scan newest backup in your folder",
                                { scope.launch { vm.scanFolder()?.let { scan = it; addedThisVisit.clear() } } },
                                Modifier.fillMaxWidth(),
                            )
                        }
                        AppButton(
                            "Scan a backup file…",
                            { filePicker.launch(arrayOf("*/*")) },
                            Modifier.fillMaxWidth(),
                            if (data?.hasFolder == true) ButtonKind.SECONDARY else ButtonKind.PRIMARY,
                        )
                    }
                }
            }

            scan?.let { s ->
                item("scan-head") {
                    Column(Modifier.padding(horizontal = Space.lg)) {
                        SectionTitle("Senders in ${s.fileName}")
                        if (addedThisVisit.isNotEmpty()) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(Space.sm),
                                modifier = Modifier
                                    .padding(bottom = Space.md)
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(Radius.lg))
                                    .background(c.successBg)
                                    .padding(Space.lg),
                            ) {
                                Text(
                                    "Added ${addedThisVisit.joinToString(", ")}. Read this backup again to bring in their messages.",
                                    color = c.success,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                AppButton("Import this backup now", { vm.importScanned(s) }, Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
                items(s.senders, key = { "seen-" + normaliseSender(it.address) }) { seen ->
                    SeenSenderRow(seen, normaliseSender(seen.address) in inUseKeys) { adding = seen }
                }
                if (s.senders.isEmpty()) {
                    item("scan-empty") {
                        Text("No received SMS in this file.", color = c.muted, modifier = Modifier.padding(Space.lg))
                    }
                }
            }
        }
    }

    adding?.let { seen ->
        AlertDialog(
            onDismissRequest = { adding = null },
            title = { Text("Which bank sends “${seen.address}”?") },
            text = {
                Column {
                    Text(
                        "Its messages will be read with that bank's formats. To add a bank that is not listed, load a rules JSON with its templates in Settings.",
                        color = c.muted,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        modifier = Modifier.padding(bottom = Space.sm),
                    )
                    for (bank in rules.source.banks) {
                        Text(
                            bank.name,
                            color = c.text,
                            fontSize = 16.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(Radius.sm))
                                .clickable(role = Role.Button) {
                                    adding = null
                                    vm.setSender(seen.address, bank.id, true)
                                    addedThisVisit.add(seen.address)
                                }
                                .padding(vertical = 12.dp, horizontal = 4.dp),
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { adding = null }) { Text("Cancel", color = c.muted) } },
            containerColor = c.card,
            titleContentColor = c.text,
            textContentColor = c.text,
        )
    }
}

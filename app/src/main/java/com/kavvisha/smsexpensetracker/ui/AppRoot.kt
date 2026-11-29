package com.kavvisha.smsexpensetracker.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kavvisha.smsexpensetracker.ui.screens.MonthListScreen
import com.kavvisha.smsexpensetracker.ui.screens.MonthScreen
import com.kavvisha.smsexpensetracker.ui.screens.SendersScreen
import com.kavvisha.smsexpensetracker.ui.screens.SettingsScreen
import com.kavvisha.smsexpensetracker.ui.screens.TimelineScreen
import com.kavvisha.smsexpensetracker.ui.screens.VendorsScreen
import com.kavvisha.smsexpensetracker.ui.theme.LocalPalette
import com.kavvisha.smsexpensetracker.ui.theme.Radius
import com.kavvisha.smsexpensetracker.ui.theme.Space

/** Routes: "list", "month:YYYY-MM", "settings". The stack is saved as one string. */
private const val ROUTE_SEPARATOR = "|"

@Composable
fun AppRoot(vm: AppViewModel) {
    val c = LocalPalette.current
    val startup by vm.startup.collectAsStateWithLifecycle()
    val rulesState by vm.rules.collectAsStateWithLifecycle()

    Box(
        Modifier
            .fillMaxSize()
            .background(c.bg),
    ) {
        val ready = startup as? Startup.Ready
        val rs = rulesState
        when {
            startup is Startup.Failed -> Text(
                "Could not open the database: ${(startup as Startup.Failed).message}",
                color = c.danger,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(Space.xl),
            )
            ready == null || rs == null -> CircularProgressIndicator(color = c.accent, modifier = Modifier.align(Alignment.Center))
            else -> Navigation(vm, rs)
        }
    }

    DialogHost(vm)
    BusyOverlay(vm)
}

@Composable
private fun Navigation(vm: AppViewModel, rulesState: RulesState) {
    val version by vm.version.collectAsStateWithLifecycle()
    val actions = rememberImportActions(vm)
    var stackText by rememberSaveable { mutableStateOf("list") }
    val stack = stackText.split(ROUTE_SEPARATOR)
    val route = stack.last()
    val holder = rememberSaveableStateHolder()

    fun push(r: String) {
        stackText = (stack + r).joinToString(ROUTE_SEPARATOR)
    }

    fun pop() {
        if (stack.size > 1) stackText = stack.dropLast(1).joinToString(ROUTE_SEPARATOR)
    }

    BackHandler(enabled = stack.size > 1) { pop() }

    val tabs = listOf("list", "timeline", "vendors:all", "settings")
    val labels = listOf("Spending", "Categories", "Vendors", "Settings")
    val icons = listOf(Icons.Default.DateRange, Icons.Default.List, Icons.Default.ShoppingCart, Icons.Default.Settings)
    Column(Modifier.fillMaxSize()) {
    Box(Modifier.weight(1f)) {
    holder.SaveableStateProvider(route) {
        when {
            route.startsWith("month:") -> {
                val month = route.removePrefix("month:")
                MonthScreen(vm, rulesState.rules, version, month, ::pop, onOpenVendors = { push("vendors:$month") })
            }
            route.startsWith("vendors:") -> {
                val month = route.removePrefix("vendors:").takeIf { it != "all" }
                VendorsScreen(vm, rulesState.rules, version, month, ::pop)
            }
            route == "settings" -> SettingsScreen(vm, rulesState, version, actions, ::pop, onOpenSenders = { push("senders") })
            route == "senders" -> SendersScreen(vm, rulesState.rules, version, ::pop)
            route == "timeline" -> TimelineScreen(
                vm, rulesState.rules, version, ::pop,
                onOpenMonth = { push("month:$it") },
                onOpenVendors = { push("vendors:all") },
            )
            else -> MonthListScreen(
                vm = vm,
                rules = rulesState.rules,
                version = version,
                actions = actions,
                onOpenMonth = { push("month:$it") },
                onOpenSettings = { push("settings") },
                onOpenSenders = { push("senders") },
                onOpenTimeline = { push("timeline") },
                onOpenAllVendors = { push("vendors:all") },
            )
        }
    }
    }
    if (route in tabs) {
        NavigationBar(containerColor = LocalPalette.current.bg) {
            tabs.forEachIndexed { index, destination ->
                NavigationBarItem(
                    selected = route == destination,
                    onClick = { stackText = destination },
                    icon = { Icon(icons[index], contentDescription = labels[index]) },
                    alwaysShowLabel = false,
                )
            }
        }
    }
    }
}

@Composable
private fun DialogHost(vm: AppViewModel) {
    val c = LocalPalette.current
    val dialog by vm.dialog.collectAsStateWithLifecycle()
    val d = dialog ?: return
    AlertDialog(
        onDismissRequest = { vm.dismissDialog() },
        title = { Text(d.title) },
        text = { Text(d.message, lineHeight = 20.sp) },
        confirmButton = {
            TextButton(onClick = {
                vm.dismissDialog()
                d.onConfirm?.invoke()
            }) {
                Text(d.confirmLabel, color = if (d.destructive) c.danger else c.accent, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = d.dismissLabel?.let { label ->
            {
                TextButton(onClick = { vm.dismissDialog() }) { Text(label, color = c.muted) }
            }
        },
        containerColor = c.card,
        titleContentColor = c.text,
        textContentColor = c.text,
    )
}

@Composable
private fun BusyOverlay(vm: AppViewModel) {
    val c = LocalPalette.current
    val busy by vm.busy.collectAsStateWithLifecycle()
    val b = busy ?: return
    Dialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Space.md),
            modifier = Modifier
                .widthIn(max = 360.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(Radius.lg))
                .background(c.card)
                .padding(Space.xl),
        ) {
            CircularProgressIndicator(color = c.accent)
            Text(b.title, color = c.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2)
            b.detail?.let { Text(it, color = c.muted, textAlign = TextAlign.Center) }
            b.progress?.let { p ->
                LinearProgressIndicator(
                    progress = { p },
                    color = c.accent,
                    trackColor = c.chip,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                )
            }
        }
    }
}

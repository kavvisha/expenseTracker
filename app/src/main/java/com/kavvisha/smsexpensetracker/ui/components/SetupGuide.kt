package com.kavvisha.smsexpensetracker.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.kavvisha.smsexpensetracker.data.SuperBackup
import com.kavvisha.smsexpensetracker.ui.ImportActions
import com.kavvisha.smsexpensetracker.ui.theme.LocalPalette
import com.kavvisha.smsexpensetracker.ui.theme.Space

@Composable
private fun Step(number: Int, title: String, body: String, action: (@Composable () -> Unit)? = null) {
    val c = LocalPalette.current
    Row(horizontalArrangement = Arrangement.spacedBy(Space.md)) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(c.accent),
        ) {
            Text(number.toString(), color = c.accentText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = c.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(body, color = c.muted, fontSize = 13.sp, lineHeight = 19.sp)
            if (action != null) Box(Modifier.padding(top = 4.dp)) { action() }
        }
    }
}

/**
 * How-to shown while there is nothing to show yet: back up SMS with
 * Super Backup into a folder, then point this app at the same folder.
 */
@Composable
fun SetupGuide(folderName: String?, actions: ImportActions, onOpenSenders: () -> Unit) {
    val c = LocalPalette.current
    val context = LocalContext.current
    var installed by remember { mutableStateOf(SuperBackup.isInstalled(context)) }
    // Re-check when the user comes back from Google Play.
    LifecycleResumeEffect(Unit) {
        installed = SuperBackup.isInstalled(context)
        onPauseOrDispose { }
    }

    AppCard(verticalSpacing = true) {
        Text("How to get started", color = c.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text(
            "This app reads an SMS backup made by Super Backup. It never reads your messages directly.",
            color = c.muted,
            fontSize = 13.sp,
            lineHeight = 19.sp,
        )

        Step(
            1,
            "Install Super Backup",
            "Get “Super Backup: SMS & Contacts” from the Google Play Store.",
        ) {
            AppButton(
                if (installed) "Open Super Backup" else "Get Super Backup on Google Play",
                { SuperBackup.open(context) },
                kind = ButtonKind.SECONDARY,
            )
        }
        Step(
            2,
            "Set the backup path in Super Backup",
            "In Super Backup's settings, set the backup path to a folder you can find again, for example a folder in your " +
                "phone's internal storage. Remember this folder: this app must use the same one.",
        )
        Step(
            3,
            "Back up your SMS",
            "In Super Backup, back up SMS. It saves an .xml file in the backup path. For automatic updates, turn on " +
                "scheduled SMS backups in Super Backup so a new file appears regularly.",
        )
        Step(
            4,
            "Choose the same folder here",
            if (folderName == null) {
                "Tap below and pick the folder you set as the backup path in Super Backup, then tap Refresh. Refresh always reads " +
                    "the newest backup there and adds only new messages."
            } else {
                "Folder chosen: $folderName. It must be the same folder as Super Backup's backup path. Tap Refresh to read the " +
                    "newest backup."
            },
        ) {
            if (folderName == null) {
                AppButton("Choose backup folder", actions.chooseFolder)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    AppButton("Refresh", actions.refreshFromFolder)
                    AppButton("Change folder", actions.chooseFolder, kind = ButtonKind.SECONDARY)
                }
            }
        }
        Step(
            5,
            "Check your bank senders (optional)",
            "Only SMS from your banks' senders are read. Switch off senders that send promotions, or add the name your bank texts under.",
        ) {
            AppButton("Choose SMS senders", onOpenSenders, kind = ButtonKind.SECONDARY)
        }

        Text(
            "Have a single backup file instead? Use Import file above. Only messages from the bank senders you choose are " +
                "stored, and your messages never leave this phone.",
            color = c.muted,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

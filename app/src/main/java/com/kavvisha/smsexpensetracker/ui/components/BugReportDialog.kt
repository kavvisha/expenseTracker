package com.kavvisha.smsexpensetracker.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kavvisha.smsexpensetracker.core.BugReport
import com.kavvisha.smsexpensetracker.core.CreatedIssue
import com.kavvisha.smsexpensetracker.core.IssueSendError
import com.kavvisha.smsexpensetracker.core.bugReportBody
import com.kavvisha.smsexpensetracker.core.bugReportTitle
import com.kavvisha.smsexpensetracker.ui.AppViewModel
import com.kavvisha.smsexpensetracker.ui.theme.LocalPalette
import com.kavvisha.smsexpensetracker.ui.theme.Radius
import com.kavvisha.smsexpensetracker.ui.theme.Space
import kotlinx.coroutines.launch

private enum class Step { WRITE, REVIEW, SENDING, SENT, FAILED }

/**
 * Write a bug report, review exactly what will be sent, then send it.
 * With a token in the build the app creates the GitHub issue itself;
 * otherwise (or if sending fails) GitHub opens prefilled in the browser.
 */
@Composable
fun BugReportDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    val c = LocalPalette.current
    val scope = rememberCoroutineScope()
    var step by rememberSaveable { mutableStateOf(Step.WRITE) }
    var title by rememberSaveable { mutableStateOf("") }
    var what by rememberSaveable { mutableStateOf("") }
    var steps by rememberSaveable { mutableStateOf("") }
    var reporter by rememberSaveable { mutableStateOf("") }
    var includeDevice by rememberSaveable { mutableStateOf(true) }
    var report by remember { mutableStateOf<BugReport?>(null) }
    var created by remember { mutableStateOf<CreatedIssue?>(null) }
    var error by remember { mutableStateOf("") }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = c.card,
        unfocusedContainerColor = c.card,
        focusedBorderColor = c.accent,
        unfocusedBorderColor = c.border,
    )

    fun send() {
        val r = report ?: return
        if (!vm.canSendIssues) {
            vm.openBugReport(r)
            onDismiss()
            return
        }
        step = Step.SENDING
        scope.launch {
            try {
                created = vm.sendBugReport(r)
                step = Step.SENT
            } catch (e: IssueSendError) {
                error = e.message ?: "Unknown error"
                step = Step.FAILED
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
                step = Step.FAILED
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (step != Step.SENDING) onDismiss() },
        title = {
            Text(
                when (step) {
                    Step.WRITE -> "Report a bug"
                    Step.REVIEW -> "Check your report"
                    Step.SENDING -> "Sending…"
                    Step.SENT -> "Report sent"
                    Step.FAILED -> "Not sent"
                },
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                when (step) {
                    Step.WRITE -> {
                        Text(
                            "Your report becomes an issue in ${vm.issuesRepo} on GitHub. Please don't paste bank SMS or account numbers.",
                            color = c.muted,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                        )
                        OutlinedTextField(
                            value = title, onValueChange = { title = it }, singleLine = true,
                            label = { Text("Short title") }, shape = RoundedCornerShape(Radius.md), colors = fieldColors,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = what, onValueChange = { what = it }, minLines = 3, maxLines = 6,
                            label = { Text("What happened?") }, shape = RoundedCornerShape(Radius.md), colors = fieldColors,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = steps, onValueChange = { steps = it }, minLines = 2, maxLines = 5,
                            label = { Text("Steps to reproduce (optional)") }, shape = RoundedCornerShape(Radius.md), colors = fieldColors,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = reporter, onValueChange = { reporter = it }, singleLine = true,
                            label = { Text("Your name or contact (optional)") }, shape = RoundedCornerShape(Radius.md), colors = fieldColors,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable(role = Role.Checkbox) { includeDevice = !includeDevice },
                        ) {
                            Checkbox(
                                checked = includeDevice,
                                onCheckedChange = { includeDevice = it },
                                colors = CheckboxDefaults.colors(checkedColor = c.accent),
                            )
                            Text("Include app version, Android version and phone model", color = c.text, fontSize = 13.sp)
                        }
                    }
                    Step.REVIEW -> {
                        val r = report
                        Text(
                            if (vm.canSendIssues) {
                                "This exact text will be sent to GitHub as a new issue in ${vm.issuesRepo}. Nothing else is sent."
                            } else {
                                "GitHub will open in your browser with this text filled in; tap Submit there (a GitHub account is needed)."
                            },
                            color = c.muted,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                        )
                        if (r != null) {
                            Text(bugReportTitle(r), color = c.text, fontWeight = FontWeight.Bold)
                            val shape = RoundedCornerShape(Radius.md)
                            Text(
                                bugReportBody(r),
                                color = c.text,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(shape)
                                    .background(c.bg)
                                    .border(0.5.dp, c.border, shape)
                                    .padding(Space.md),
                            )
                        }
                    }
                    Step.SENDING -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                        CircularProgressIndicator(color = c.accent, modifier = Modifier.size(24.dp), strokeWidth = 3.dp)
                        Text("Creating the issue on GitHub…", color = c.text)
                    }
                    Step.SENT -> Text(
                        "Thank you! Your report was filed as issue #${created?.number} in ${vm.issuesRepo}.",
                        color = c.text,
                        lineHeight = 20.sp,
                    )
                    Step.FAILED -> Text(
                        "$error\n\nYou can open GitHub in the browser instead, with the same report filled in.",
                        color = c.text,
                        lineHeight = 20.sp,
                    )
                }
            }
        },
        confirmButton = {
            when (step) {
                Step.WRITE -> TextButton(
                    enabled = what.isNotBlank(),
                    onClick = {
                        scope.launch {
                            report = BugReport(title, what, steps, if (includeDevice) vm.diagnostics() else null, reporter)
                            step = Step.REVIEW
                        }
                    },
                ) { Text("Review", color = if (what.isNotBlank()) c.accent else c.muted, fontWeight = FontWeight.SemiBold) }
                Step.REVIEW -> TextButton(onClick = ::send) {
                    Text(if (vm.canSendIssues) "Send to GitHub" else "Open GitHub", color = c.accent, fontWeight = FontWeight.SemiBold)
                }
                Step.SENDING -> {}
                Step.SENT -> TextButton(onClick = onDismiss) { Text("Done", color = c.accent, fontWeight = FontWeight.SemiBold) }
                Step.FAILED -> TextButton(onClick = {
                    report?.let { vm.openBugReport(it) }
                    onDismiss()
                }) { Text("Open in browser", color = c.accent, fontWeight = FontWeight.SemiBold) }
            }
        },
        dismissButton = {
            when (step) {
                Step.WRITE -> TextButton(onClick = onDismiss) { Text("Cancel", color = c.muted) }
                Step.REVIEW -> TextButton(onClick = { step = Step.WRITE }) { Text("Back", color = c.muted) }
                Step.FAILED -> TextButton(onClick = onDismiss) { Text("Close", color = c.muted) }
                else -> {}
            }
        },
        containerColor = c.card,
        titleContentColor = c.text,
        textContentColor = c.text,
    )
}

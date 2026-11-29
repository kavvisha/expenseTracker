package com.kavvisha.smsexpensetracker.core

import java.net.URLEncoder

/** Who made the app, shown in Settings → About. */
const val DEVELOPER_NAME = "Kavisha Samarasinghe"

/** GitHub repository that receives bug reports ("owner/name"). */
const val ISSUES_REPO = "kavvisha/expenses-tracker-offline"

/** Technical details a report may include. Never SMS text, amounts, accounts or vendors. */
data class Diagnostics(
    val appVersion: String,
    val androidVersion: String,
    val device: String,
    val bankSmsStored: Int,
    val months: Int,
    val customRules: Boolean,
)

data class BugReport(
    val title: String,
    val whatHappened: String,
    val steps: String,
    val diagnostics: Diagnostics?,
    /** Optional name or contact; issues sent by the app are all authored by the token's owner. */
    val reporter: String = "",
)

fun bugReportTitle(report: BugReport): String = report.title.trim().ifEmpty { "Bug report" }.take(200)

/** GitHub's URL limit is about 8 KB; keep the free text well inside it. */
private const val MAX_FIELD = 2500

fun bugReportBody(report: BugReport): String = buildString {
    appendLine("### What happened")
    appendLine(report.whatHappened.trim().take(MAX_FIELD).ifEmpty { "_Not described._" })
    if (report.steps.isNotBlank()) {
        appendLine()
        appendLine("### Steps to reproduce")
        appendLine(report.steps.trim().take(MAX_FIELD))
    }
    report.diagnostics?.let { d ->
        appendLine()
        appendLine("### Device")
        appendLine("- App: ${d.appVersion}")
        appendLine("- Android: ${d.androidVersion}")
        appendLine("- Phone: ${d.device}")
        appendLine("- Data: ${d.bankSmsStored} bank SMS, ${d.months} months, ${if (d.customRules) "custom" else "built-in"} rules")
    }
    if (report.reporter.isNotBlank()) {
        appendLine()
        appendLine("Reported by: ${report.reporter.trim().take(200)}")
    }
    appendLine()
    append("_Sent from SMS Expense Tracker. No SMS text or amounts are included._")
}

private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

/**
 * GitHub's "new issue" page with the report filled in. The app has no internet
 * permission: the browser opens the page and the reporter submits it there.
 */
fun bugReportUrl(report: BugReport, repo: String = ISSUES_REPO): String =
    "https://github.com/$repo/issues/new?labels=bug&title=${enc(bugReportTitle(report))}&body=${enc(bugReportBody(report))}"

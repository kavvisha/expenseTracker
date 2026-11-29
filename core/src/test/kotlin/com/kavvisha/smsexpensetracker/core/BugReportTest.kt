package com.kavvisha.smsexpensetracker.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI
import java.net.URLDecoder

class BugReportTest {
    private val diagnostics = Diagnostics("1.0.0 (1)", "17 (API 37)", "samsung SM-S928B", 87, 3, customRules = false)

    private fun query(url: String): Map<String, String> =
        URI(url).rawQuery.split('&').associate {
            val (k, v) = it.split('=', limit = 2)
            k to URLDecoder.decode(v, "UTF-8")
        }

    @Test
    fun buildsAPrefilledNewIssueUrl() {
        val url = bugReportUrl(BugReport("Refresh & import fails", "Tapped Refresh, got an error.", "1. Open app\n2. Refresh", diagnostics))
        assertTrue(url.startsWith("https://github.com/$ISSUES_REPO/issues/new?"))
        val q = query(url)
        assertEquals("bug", q["labels"])
        assertEquals("Refresh & import fails", q["title"])
        val body = q.getValue("body")
        assertTrue(body.contains("### What happened\nTapped Refresh, got an error."))
        assertTrue(body.contains("### Steps to reproduce\n1. Open app\n2. Refresh"))
        assertTrue(body.contains("- Phone: samsung SM-S928B"))
        assertTrue(body.contains("- Data: 87 bank SMS, 3 months, built-in rules"))
        assertFalse("spaces must not become '+'", url.contains("+"))
    }

    @Test
    fun diagnosticsAndStepsAreOptionalAndTextIsCapped() {
        val body = bugReportBody(BugReport("", "x".repeat(10_000), "", null))
        assertFalse(body.contains("### Device"))
        assertFalse(body.contains("### Steps"))
        assertTrue(body.length < 3000)
        assertEquals("Bug report", query(bugReportUrl(BugReport(" ", "", "", null)))["title"])
    }
}

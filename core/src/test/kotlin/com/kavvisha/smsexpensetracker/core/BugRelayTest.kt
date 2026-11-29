package com.kavvisha.smsexpensetracker.core

import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress

/** Runs sendToBugRelay against a local fake of the bug-relay Worker (same contract as bug-relay/src/index.js). */
class BugRelayTest {
    private lateinit var server: HttpServer
    private var status = 201
    private var response = """{"number": 42, "url": "https://github.com/me/repo/issues/42"}"""
    private val seen = mutableMapOf<String, String>()

    private val base get() = "http://127.0.0.1:${server.address.port}"

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            seen["method"] = ex.requestMethod
            seen["path"] = ex.requestURI.path
            seen["key"] = ex.requestHeaders.getFirst("X-App-Key") ?: ""
            seen["auth"] = ex.requestHeaders.getFirst("Authorization") ?: ""
            seen["body"] = ex.requestBody.readBytes().toString(Charsets.UTF_8)
            val bytes = response.toByteArray()
            ex.sendResponseHeaders(status, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
    }

    @After
    fun stop() = server.stop(0)

    @Test
    fun postsTheReportWithTheAppKeyAndReturnsTheIssue() {
        val report = BugReport("Refresh fails", "It crashed “badly”", "", null, reporter = "Nimal")
        val issue = sendToBugRelay(base, "k3y", bugReportTitle(report), bugReportBody(report))
        assertEquals(CreatedIssue(42, "https://github.com/me/repo/issues/42"), issue)
        assertEquals("POST", seen["method"])
        assertEquals("/report", seen["path"])
        assertEquals("k3y", seen["key"])
        assertEquals("", seen["auth"]) // no GitHub token ever leaves the app
        val sent = Json.parseToJsonElement(seen.getValue("body")).jsonObject
        assertEquals("Refresh fails", sent.getValue("title").jsonPrimitive.content)
        assertTrue(sent.getValue("body").jsonPrimitive.content.contains("Reported by: Nimal"))
        assertEquals("bug", sent.getValue("labels").jsonArray.single().jsonPrimitive.content)
    }

    @Test
    fun acceptsTheRelayUrlWithOrWithoutReport() {
        sendToBugRelay("$base/report", "k", "t", "b")
        assertEquals("/report", seen["path"])
        sendToBugRelay("$base/", "k", "t", "b")
        assertEquals("/report", seen["path"])
    }

    @Test
    fun turnsRelayErrorsIntoReadableMessages() {
        for ((code, expected) in listOf(
            401 to "did not accept this app's key",
            413 to "too long",
            429 to "Too many reports",
            502 to "GitHub did not accept the report (GitHub refused the report (401))",
        )) {
            status = code
            response = if (code == 502) """{"error": "GitHub refused the report (401)"}""" else """{"error": "nope"}"""
            try {
                sendToBugRelay(base, "k", "t", "b")
                fail("Expected an error for $code")
            } catch (e: IssueSendError) {
                assertTrue("$code: ${e.message}", e.message!!.contains(expected))
            }
        }
    }

    @Test
    fun reportsWhenTheRelayCannotBeReached() {
        server.stop(0)
        try {
            sendToBugRelay(base, "k", "t", "b", timeoutMs = 2000)
            fail("Expected an error")
        } catch (e: IssueSendError) {
            assertTrue(e.message!!.contains("Could not reach"))
        }
    }
}

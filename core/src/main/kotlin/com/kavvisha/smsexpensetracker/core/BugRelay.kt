package com.kavvisha.smsexpensetracker.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class CreatedIssue(val number: Int, val url: String)

/** A readable reason the report could not be sent; the UI offers the browser instead. */
class IssueSendError(message: String) : Exception(message)

/**
 * Sends a report to the bug relay (a Cloudflare Worker, see bug-relay/), which
 * creates the GitHub issue with a token kept on the server. The app only holds
 * the relay's address and an app key that lets it file reports and nothing else.
 */
fun sendToBugRelay(
    relayUrl: String,
    appKey: String,
    title: String,
    body: String,
    labels: List<String> = listOf("bug"),
    timeoutMs: Int = 15_000,
): CreatedIssue {
    val endpoint = relayUrl.trimEnd('/').let { if (it.endsWith("/report")) it else "$it/report" }
    val payload = JsonObject(
        mapOf(
            "title" to JsonPrimitive(title),
            "body" to JsonPrimitive(body),
            "labels" to JsonArray(labels.map { JsonPrimitive(it) }),
        ),
    ).toString().toByteArray(Charsets.UTF_8)

    val unreachable = "Could not reach the report service. Check the internet connection and try again."
    val conn = try {
        (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            doOutput = true
            setRequestProperty("X-App-Key", appKey)
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("User-Agent", "SmsExpenseTracker-Android")
            outputStream.use { it.write(payload) }
        }
    } catch (e: IOException) {
        throw IssueSendError(unreachable)
    }

    try {
        val code = try {
            conn.responseCode
        } catch (e: IOException) {
            throw IssueSendError(unreachable)
        }
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
        val json = try {
            Json.parseToJsonElement(text).jsonObject
        } catch (_: Exception) {
            null
        }
        if (code == 201 && json != null) {
            val number = json["number"]?.jsonPrimitive?.intOrNull
            val url = json["url"]?.jsonPrimitive?.content
            if (number != null && url != null) return CreatedIssue(number, url)
        }
        val message = json?.get("error")?.jsonPrimitive?.content ?: "error $code"
        throw IssueSendError(
            when (code) {
                401 -> "The report service did not accept this app's key. A newer version of the app may be needed."
                413 -> "The report is too long. Shorten it and try again."
                429 -> "Too many reports were sent just now. Try again in a minute."
                502 -> "GitHub did not accept the report ($message)."
                else -> "The report service returned an error ($message)."
            },
        )
    } finally {
        conn.disconnect()
    }
}

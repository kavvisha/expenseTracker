package com.kavvisha.smsexpensetracker.core

import java.security.MessageDigest

private val HEX = "0123456789abcdef".toCharArray()

/** Hex SHA-256 of a string (UTF-8). */
fun sha256Hex(text: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
    val out = CharArray(digest.size * 2)
    for ((i, b) in digest.withIndex()) {
        val v = b.toInt() and 0xff
        out[i * 2] = HEX[v ushr 4]
        out[i * 2 + 1] = HEX[v and 0x0f]
    }
    return String(out)
}

/**
 * Unique key for a message: hash(address + date + body). A unit separator
 * keeps "ab"+"c" and "a"+"bc" apart. 128 bits is plenty for a personal inbox.
 * Same formula as the Expo app, so ids match across the two builds.
 */
fun smsId(address: String, dateMs: Long, body: String): String =
    sha256Hex("$address\u001f$dateMs\u001f$body").substring(0, 32)

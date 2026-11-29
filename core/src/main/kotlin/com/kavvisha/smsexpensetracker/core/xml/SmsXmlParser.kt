package com.kavvisha.smsexpensetracker.core.xml

import java.io.Reader
import java.io.StringReader

/** One `<sms>` element from an SMS Backup & Restore style XML file. */
data class RawSms(
    val address: String,
    /** Epoch milliseconds, from the `date` attribute (not the human `time`). */
    val dateMs: Long,
    /** `1` = received, `2` = sent, … */
    val type: String,
    val body: String,
)

/**
 * Streaming parser for SMS backups: reads the XML in blocks and reports each
 * `<sms>` through the callback. Never builds a DOM, so memory stays flat as
 * files grow, and it is lenient: one malformed message must not abort an import.
 *
 * SMS Backup & Restore writes emoji as two numeric references to UTF-16
 * surrogate halves (e.g. `&#55357;&#56832;`). Strict XML parsers reject them;
 * here each reference becomes its UTF-16 unit, so the pair restores the emoji.
 */
class SmsXmlParser(private val reader: Reader, private val onSms: (RawSms) -> Unit) {
    /** Non-fatal problems (bad entities, truncated file, …). Capped at 50. */
    val warnings = mutableListOf<String>()

    /** Number of `<sms>` elements seen (including ones the callback ignores). */
    var count = 0
        private set

    /** The `count` attribute on the root element, when present. */
    var declaredCount: Int? = null
        private set

    private val buf = CharArray(64 * 1024)
    private var pos = 0
    private var len = 0
    private var started = false

    private fun warn(message: String) {
        if (warnings.size < 50) warnings.add(message)
    }

    private fun read(): Int {
        if (pos >= len) {
            len = reader.read(buf)
            pos = 0
            if (len <= 0) {
                len = 0
                return -1
            }
            if (!started) {
                started = true
                if (buf[0] == '﻿') pos = 1 // byte-order mark
                if (pos >= len) return read()
            }
        }
        return buf[pos++].code
    }

    private fun peek(): Int {
        val c = read()
        if (c >= 0) pos--
        return c
    }

    /** Parses the whole input. Call once. */
    fun parse() {
        while (true) {
            var c = read()
            if (c < 0) return
            if (c != '<'.code) continue // text between elements is not needed
            c = read()
            when (c) {
                -1 -> return
                '?'.code -> skipPast("?>")
                '!'.code -> skipMarkupDeclaration()
                '/'.code -> skipPast(">")
                else -> startTag(c.toChar())
            }
        }
    }

    private fun skipPast(terminator: String) {
        var matched = 0
        while (true) {
            val c = read()
            if (c < 0) {
                warn("unexpected end of file (expected \"$terminator\")")
                return
            }
            if (c == terminator[matched].code) {
                matched++
                if (matched == terminator.length) return
            } else {
                matched = if (c == terminator[0].code) 1 else 0
            }
        }
    }

    /** `<!-- … -->`, `<![CDATA[ … ]]>` or `<!DOCTYPE … [ … ]>`. */
    private fun skipMarkupDeclaration() {
        if (peek() == '-'.code) {
            read()
            if (peek() == '-'.code) read()
            skipPast("-->")
            return
        }
        if (peek() == '['.code) {
            skipPast("]]>")
            return
        }
        var depth = 0
        while (true) {
            val c = read()
            if (c < 0) return
            when (c) {
                '['.code -> depth++
                ']'.code -> depth--
                '>'.code -> if (depth <= 0) return
            }
        }
    }

    private fun isNameEnd(c: Int) = c < 0 || c == '>'.code || c == '/'.code || isSpace(c)

    private fun isSpace(c: Int) = c == ' '.code || c == '\n'.code || c == '\r'.code || c == '\t'.code

    private fun skipSpaces(): Int {
        var c = peek()
        while (c >= 0 && isSpace(c)) {
            read()
            c = peek()
        }
        return c
    }

    private fun startTag(first: Char) {
        val name = StringBuilder().append(first)
        while (!isNameEnd(peek())) name.append(read().toChar())
        val tag = name.toString()
        val keep = tag == "sms" || tag == "allsms" || tag == "smses"
        val attrs = if (keep) HashMap<String, String>(32) else null

        while (true) {
            val c = skipSpaces()
            if (c < 0) {
                warn("unexpected end of file in <$tag>")
                return
            }
            if (c == '>'.code) {
                read()
                break
            }
            if (c == '/'.code) {
                read()
                if (peek() == '>'.code) read()
                break
            }
            val attrName = StringBuilder()
            while (true) {
                val n = peek()
                if (n < 0 || n == '='.code || n == '>'.code || n == '/'.code || isSpace(n)) break
                attrName.append(read().toChar())
            }
            if (skipSpaces() != '='.code) {
                // Attribute without a value: not valid XML; skip it.
                if (attrName.isEmpty()) read()
                warn("attribute without a value in <$tag> (#${count + 1})")
                continue
            }
            read() // '='
            val quote = skipSpaces()
            if (quote != '"'.code && quote != '\''.code) {
                warn("unquoted attribute value in <$tag> (#${count + 1})")
                continue
            }
            read()
            val value = attributeValue(quote, keep)
            if (attrs != null && value != null) attrs[attrName.toString()] = value
        }

        if (attrs == null) return
        if (tag == "allsms" || tag == "smses") {
            attrs["count"]?.toIntOrNull()?.let { declaredCount = it }
            return
        }
        count++
        val dateMs = attrs["date"]?.trim()?.toLongOrNull()
        if (dateMs == null) {
            warn("sms without a valid date (#$count)")
            return
        }
        onSms(
            RawSms(
                address = (attrs["address"] ?: "").trim(),
                dateMs = dateMs,
                type = attrs["type"] ?: "",
                body = attrs["body"] ?: "",
            ),
        )
    }

    /** Reads up to the closing quote, decoding entities. Returns null when not kept. */
    private fun attributeValue(quote: Int, keep: Boolean): String? {
        val out = if (keep) StringBuilder() else null
        while (true) {
            val c = read()
            if (c < 0) {
                warn("unexpected end of file in an attribute value")
                return out?.toString()
            }
            when (c) {
                quote -> return out?.toString()
                // Attribute-value normalisation (XML 1.0 §3.3.3): literal line breaks and tabs become spaces.
                '\r'.code -> {
                    if (peek() == '\n'.code) read()
                    out?.append(' ')
                }
                '\n'.code, '\t'.code -> out?.append(' ')
                '&'.code -> entity(out)
                else -> out?.append(c.toChar())
            }
        }
    }

    private fun entity(out: StringBuilder?) {
        val raw = StringBuilder()
        while (raw.length < 12) {
            val n = peek()
            if (n < 0 || n == ';'.code || n == '"'.code || n == '\''.code || n == '&'.code || n == '<'.code || isSpace(n)) break
            raw.append(read().toChar())
        }
        if (peek() != ';'.code) {
            warn("unterminated entity &$raw")
            out?.append('&')?.append(raw)
            return
        }
        read() // ';'
        val text = raw.toString()
        val decoded: String? = when (text) {
            "amp" -> "&"
            "lt" -> "<"
            "gt" -> ">"
            "quot" -> "\""
            "apos" -> "'"
            else -> numericReference(text)
        }
        if (decoded == null) {
            warn("unknown entity &$text;")
            out?.append('&')?.append(text)?.append(';')
        } else {
            out?.append(decoded)
        }
    }

    private fun numericReference(text: String): String? {
        if (!text.startsWith("#")) return null
        val code = if (text.startsWith("#x") || text.startsWith("#X")) {
            text.substring(2).toIntOrNull(16)
        } else {
            text.substring(1).toIntOrNull()
        } ?: return null
        if (code < 0 || code > 0x10FFFF) return null
        // Values up to 0xFFFF become one UTF-16 unit, so surrogate halves pair up again.
        return if (code > 0xFFFF) String(Character.toChars(code)) else code.toChar().toString()
    }
}

/** Convenience for tests and small inputs: parse a whole XML string. */
fun parseSmsXml(xml: String): List<RawSms> {
    val out = mutableListOf<RawSms>()
    SmsXmlParser(StringReader(xml)) { out.add(it) }.parse()
    return out
}

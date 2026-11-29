package com.kavvisha.smsexpensetracker.core

import com.kavvisha.smsexpensetracker.core.xml.RawSms
import com.kavvisha.smsexpensetracker.core.xml.SmsXmlParser
import com.kavvisha.smsexpensetracker.core.xml.parseSmsXml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.Reader

/** Hands out at most [size] chars per read, to exercise buffer boundaries. */
private class ChunkedReader(private val text: String, private val size: Int) : Reader() {
    private var pos = 0
    override fun read(cbuf: CharArray, off: Int, len: Int): Int {
        if (pos >= text.length) return -1
        val n = minOf(len, size, text.length - pos)
        text.toCharArray(cbuf, off, pos, pos + n)
        pos += n
        return n
    }

    override fun close() = Unit
}

/** Hands out at most [size] bytes per read, splitting multi-byte UTF-8 sequences. */
private class ChunkedInputStream(private val bytes: ByteArray, private val size: Int) : InputStream() {
    private var pos = 0
    override fun read(): Int = if (pos < bytes.size) bytes[pos++].toInt() and 0xff else -1
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (pos >= bytes.size) return -1
        val n = minOf(len, size, bytes.size - pos)
        System.arraycopy(bytes, pos, b, off, n)
        pos += n
        return n
    }
}

class XmlTest {
    private val xml = """<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>
<!--File Created By SMS Backup & Restore v10.20.004 on 27/10/2026 15:00:00-->
<?xml-stylesheet type="text/xsl" href="sms.xsl"?>
<allsms count="3" backup_set="x" backup_date="1793095200000" type="full">
  <sms protocol="0" address="NationsSMS" date="1793092713035" type="1" subject="null" body="Transaction Approved on your Card 376600*****9001 for LKR 750.00 at SPAR &amp; CO Available Bal LKR 1380443.96  Call 0114315315 for any inquiry." toa="null" sc_toa="null" service_center="+9477000003" read="0" status="-1" locked="0" date_sent="1793092711000" sub_id="1" readable_date="Oct 27, 2026 2:48:33 PM" contact_name="(Unknown)" />
  <sms protocol="0" address="Friend" date="1793092800000" type="2" body="Can&apos;t talk &#55357;&#56832;&#10;later" read="1" />
  <mms date="1793092900000" msg_box="1" address="X"><parts><part seq="0" ct="text/plain" text="hi" /></parts></mms>
  <sms protocol="0" address="HNB" date="1793093000000" type="1" body="line one&#10;line two &lt;b&gt; &quot;q&quot;" read="1" />
</allsms>"""

    @Test
    fun readsSmsElementsDecodesEntitiesAndSkipsOtherElements() {
        val out = parseSmsXml(xml)
        assertEquals(3, out.size)
        assertEquals(
            RawSms(
                address = "NationsSMS",
                dateMs = 1793092713035,
                type = "1",
                body = "Transaction Approved on your Card 376600*****9001 for LKR 750.00 at SPAR & CO Available Bal LKR 1380443.96  Call 0114315315 for any inquiry.",
            ),
            out[0],
        )
        assertEquals("Can't talk 😀\nlater", out[1].body)
        assertEquals("line one\nline two <b> \"q\"", out[2].body)
    }

    @Test
    fun identicalResultsHoweverTheInputIsChunked() {
        val whole = parseSmsXml(xml)
        for (size in listOf(1, 7, 64, 333)) {
            val out = mutableListOf<RawSms>()
            val parser = SmsXmlParser(ChunkedReader(xml, size)) { out.add(it) }
            parser.parse()
            assertEquals("chunk size $size", whole, out)
            assertEquals(3, parser.declaredCount)
            assertTrue(parser.warnings.isEmpty())
        }
    }

    @Test
    fun utf8SplitAcrossByteChunksAndBomSurvive() {
        val text = "LKR ඔබගේ ගිණුම € 😀 done"
        val doc = "﻿<smses count=\"1\"><sms address=\"HNB\" date=\"1\" type=\"1\" body=\"$text\" /></smses>"
        val bytes = doc.toByteArray(Charsets.UTF_8)
        for (size in 1..5) {
            val out = mutableListOf<RawSms>()
            val parser = SmsXmlParser(InputStreamReader(ChunkedInputStream(bytes, size), Charsets.UTF_8)) { out.add(it) }
            parser.parse()
            assertEquals(text, out.single().body)
            assertEquals(1, parser.declaredCount)
        }
        val plain = parseSmsXml(String(ByteArrayInputStream(bytes).readBytes(), Charsets.UTF_8))
        assertEquals(text, plain.single().body)
    }

    @Test
    fun malformedMessagesBecomeWarningsNotFailures() {
        val bad = """<allsms><sms address="HNB" date="nope" type="1" body="x" /><sms address="HNB" date="5" type="1" body="a &bogus; b" /></allsms>"""
        val out = mutableListOf<RawSms>()
        val parser = SmsXmlParser(ChunkedReader(bad, 3)) { out.add(it) }
        parser.parse()
        assertEquals(2, parser.count)
        assertEquals("a &bogus; b", out.single().body)
        assertEquals(2, parser.warnings.size)
    }

    @Test
    fun smsIdIsStableAndSensitiveToEveryPart() {
        val id = smsId("HNB", 1, "body")
        assertTrue(Regex("^[0-9a-f]{32}$").matches(id))
        assertEquals(id, smsId("HNB", 1, "body"))
        assertNotEquals(id, smsId("HNB", 2, "body"))
        assertNotEquals(id, smsId("HNB1", 1, "body"))
        assertNotEquals(id, smsId("HNB", 1, "body "))
    }

    @Test
    fun smsIdMatchesTheExpoApp() {
        // Computed with Node from the Expo app's formula (src/core/hash.ts), so stored ids carry over.
        assertEquals("55842f8dbc5e4eb3188e0ae04e236118", smsId("HNB", 1, "body"))
    }
}

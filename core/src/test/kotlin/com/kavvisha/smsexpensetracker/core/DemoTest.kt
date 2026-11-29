package com.kavvisha.smsexpensetracker.core

import com.kavvisha.smsexpensetracker.core.db.ByteSource
import com.kavvisha.smsexpensetracker.core.db.ImportMode
import com.kavvisha.smsexpensetracker.core.db.importBackup
import com.kavvisha.smsexpensetracker.core.db.monthSummaries
import com.kavvisha.smsexpensetracker.core.rules.builtinRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.InputStream

class DemoTest {
    private val file = File(System.getProperty("demoBackup") ?: "../samples/demo-sms-backup.xml")

    private fun source() = object : ByteSource {
        override val name = file.name
        override val size = file.length()
        override fun open(): InputStream = file.inputStream()
    }

    @Test
    fun theBundledDemoBackupImportsCleanly() {
        JdbcSqlDb().use { db ->
            val rules = builtinRules()
            val first = importBackup(db, rules, source(), ImportMode.FILE)
            assertEquals(88, first.scanned)
            assertEquals(87, first.newSms) // the personal message is never stored
            assertTrue(first.warnings.toString(), first.warnings.isEmpty())

            val months = monthSummaries(db, rules)
            assertEquals(
                listOf(
                    listOf("2026-10", 1, 1, 0),
                    listOf("2026-09", 0, 0, 0),
                    listOf("2026-08", 0, 0, 0),
                ),
                months.map { listOf(it.month, it.gaps, it.unrecognised, it.estimated) },
            )

            val again = importBackup(db, rules, source(), ImportMode.FULL)
            assertEquals(0, again.newSms)
        }
    }
}

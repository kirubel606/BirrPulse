package com.mysuperapp.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupTest {
    private val payload = Backup.Payload(
        createdAt = 1_765_000_000_000L,
        messages = listOf(
            Backup.Message("CBE", "Dear Customer your Account 1*****0497 has been debited with ETB 500.00. Your Current Balance is ETB 1,234.56", 1L),
            Backup.Message("127", "Dear Customer, You have received ETB 200.00 from ተስፋዬ (2519****1234). Your current balance is ETB 900.00.", 2L),
        ),
        tracked = setOf("CBE:1-0497", "TELEBIRR"),
        aliases = mapOf("CBE:1-1396" to "CBE:1-0497"),
        setupDone = true,
        goals = listOf(
            Goal(0, "New phone", java.math.BigDecimal("45000.00"), java.time.LocalDate.of(2027, 3, 1), "Samsung", 5L, null),
            Goal(0, "School fees", java.math.BigDecimal("12000"), null, "", 6L, 7L),
        ),
    )

    @Test
    fun roundTrip() {
        val file = Backup.encrypt(payload, "secret123".toCharArray())
        assertFalse("must not contain plain text", String(file, Charsets.ISO_8859_1).contains("Customer"))
        assertEquals(payload, Backup.decrypt(file, "secret123".toCharArray()))
    }

    @Test
    fun wrongPasswordIsRejected() {
        val file = Backup.encrypt(payload, "secret123".toCharArray())
        assertThrows(Backup.WrongPassword::class.java) { Backup.decrypt(file, "secret124".toCharArray()) }
    }

    @Test
    fun otherFilesAreRejected() {
        assertThrows(Backup.NotABackup::class.java) { Backup.decrypt("hello world, not a backup at all....".toByteArray(), "x".toCharArray()) }
    }
}

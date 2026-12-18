package com.mysuperapp.ledger

import com.mysuperapp.parser.RawSms
import com.mysuperapp.parser.SmsParser
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal
import java.time.ZoneId

class LedgerTest {
    private val zone = ZoneId.of("Africa/Addis_Ababa")
    private var nextId = 1L
    private val minute = 60_000L

    private fun cbe(body: String, at: Long) =
        SmsParser.parse(RawSms(nextId++, "CBE", "$body Thanks for Banking with CBE.", at), zone)!!

    private fun debit(amount: String, balance: String, at: Long, ref: String) =
        cbe("Dear A your Account 1*****7351 has been debited with ETB$amount . Your Current Balance is ETB $balance. https://apps.cbe.com.et:100/?id=$ref", at)

    private fun credit(amount: String, balance: String, at: Long, ref: String) =
        cbe("Dear A your Account 1*****7351 has been Credited with ETB $amount. Your Current Balance is ETB $balance https://apps.cbe.com.et:100/?id=$ref", at)

    private fun bd(s: String) = BigDecimal(s)
    private fun assertMoney(expected: String, actual: BigDecimal?) =
        assertEquals("expected $expected, was $actual", 0, bd(expected).compareTo(actual))

    @Test fun consistentChainIsVerified() {
        val msgs = listOf(
            credit("1,000.00", "1,000.00", 0, "FT0000000001"),
            debit("250.00", "750.00", 10 * minute, "FT0000000002"),
            credit("100.00", "850.00", 20 * minute, "FT0000000003"),
        )
        val l = Ledger.build(msgs).getValue("CBE:1-7351")
        assertEquals(listOf(EntryStatus.OPENING, EntryStatus.VERIFIED, EntryStatus.VERIFIED), l.entries.map { it.status })
        assertMoney("850.00", l.latestBalance)
        val t = Totals.of(l.entries)
        assertMoney("1100", t.moneyIn)
        assertMoney("250", t.moneyOut)
        assertEquals(0, t.gapCount)
    }

    @Test fun missingSmsBecomesGapSoTotalsMatchBalance() {
        val msgs = listOf(
            credit("1,000.00", "1,000.00", 0, "FT0000000001"),
            // A 300 debit SMS is missing here.
            debit("100.00", "600.00", 60 * minute, "FT0000000002"),
        )
        val l = Ledger.build(msgs).getValue("CBE:1-7351")
        assertEquals(listOf(EntryStatus.OPENING, EntryStatus.GAP, EntryStatus.PARTLY_EXPLAINED), l.entries.map { it.status })
        assertMoney("-300", l.entries[1].change)
        val t = Totals.of(l.entries)
        assertMoney("400", t.moneyOut)
        assertMoney("300", t.unexplained)
    }

    @Test fun unknownWordingAmountComesFromBalance() {
        val msgs = listOf(
            credit("1,000.00", "1,000.00", 0, "FT0000000001"),
            cbe("Dear A ATM withdrawal on your account 1****7351. Your current balance is ETB 500.00.", 5 * minute),
        )
        val l = Ledger.build(AccountResolver.resolve(msgs)).getValue("CBE:1-7351")
        assertEquals(EntryStatus.DERIVED, l.entries[1].status)
        assertMoney("-500", l.entries[1].change)
    }

    @Test fun unknownWordingFeesAreBalanceDropMinusAmount() {
        val msgs = listOf(
            credit("1,000.00", "1,000.00", 0, "FT0000000001"),
            cbe("Dear A ETB 200.00 has been withdrawn from your account 1****7351 at ATM. Available Balance: ETB 795.50", 5 * minute),
        )
        val l = Ledger.build(AccountResolver.resolve(msgs)).getValue("CBE:1-7351")
        val e = l.entries[1]
        assertEquals(EntryStatus.DERIVED, e.status)
        assertMoney("-204.50", e.change)
        assertMoney("4.50", e.fees)
    }

    @Test fun differentMasksOfSameAccountAreOneAccount() {
        val msgs = listOf(
            credit("1,000.00", "1,000.00", 0, "FT0000000001"),
            cbe("Dear A your Account 1000****7351 has been debited with ETB100.00 . Your Current Balance is ETB 900.00. https://apps.cbe.com.et:100/?id=FT0000000002", 5 * minute),
            cbe("Dear A your Account 1***351 has been debited with ETB100.00 . Your Current Balance is ETB 800.00. https://apps.cbe.com.et:100/?id=FT0000000003", 9 * minute),
        )
        val ledgers = Ledger.build(AccountResolver.resolve(msgs))
        assertEquals(setOf("CBE:1-7351"), ledgers.keys)
        assertEquals(0, Totals.of(ledgers.getValue("CBE:1-7351").entries).gapCount)
    }

    @Test fun counterpartyAccountInUnknownWordingIsNotOurs() {
        val msgs = listOf(
            credit("1,000.00", "1,000.00", 0, "FT0000000001"),
            cbe("Dear A account 1**7611 sent ETB 50.00 to your account 1****7351. Your Current Balance is ETB 1,050.00", 5 * minute),
        )
        val ledgers = Ledger.build(AccountResolver.resolve(msgs))
        assertEquals(setOf("CBE:1-7351"), ledgers.keys)
        assertMoney("50", ledgers.getValue("CBE:1-7351").entries[1].change)
    }

    @Test fun manualMergeCombinesAccounts() {
        val msgs = listOf(
            credit("1,000.00", "1,000.00", 0, "FT0000000001"),
            cbe("Dear A your Account 2*****1234 has been debited with ETB100.00 . Your Current Balance is ETB 900.00. https://apps.cbe.com.et:100/?id=FT0000000002", 5 * minute),
        )
        val ledgers = Ledger.build(AccountResolver.resolve(msgs, mapOf("CBE:2-1234" to "CBE:1-7351")))
        assertEquals(setOf("CBE:1-7351"), ledgers.keys)
    }

    @Test fun messagesArrivingOutOfOrderAreReordered() {
        val msgs = listOf(
            credit("1,000.00", "1,000.00", 0, "FT0000000001"),
            // Same minute, delivered in the wrong order.
            debit("50.00", "900.00", 10 * minute, "FT0000000003"),
            debit("50.00", "950.00", 10 * minute + 1, "FT0000000002"),
        )
        // Sorted by time the 900 message comes first; it does not fit, the 950 one does.
        val l = Ledger.build(msgs).getValue("CBE:1-7351")
        assertEquals(listOf(EntryStatus.OPENING, EntryStatus.VERIFIED, EntryStatus.VERIFIED), l.entries.map { it.status })
        assertEquals(0, Totals.of(l.entries).gapCount)
    }

    @Test fun duplicateSmsCountedOnce() {
        val msgs = listOf(
            credit("1,000.00", "1,000.00", 0, "FT0000000001"),
            debit("250.00", "750.00", 10 * minute, "FT0000000002"),
            debit("250.00", "750.00", 10 * minute, "FT0000000002"),
        )
        val l = Ledger.build(msgs).getValue("CBE:1-7351")
        assertEquals(2, l.entries.size)
    }
}

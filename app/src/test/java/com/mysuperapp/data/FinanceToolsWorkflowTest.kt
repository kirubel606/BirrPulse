package com.mysuperapp.data

import com.mysuperapp.ledger.Ledger
import com.mysuperapp.parser.Accounts
import com.mysuperapp.parser.RawSms
import com.mysuperapp.parser.SmsParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class FinanceToolsWorkflowTest {
    private val zone = ZoneId.of("Africa/Addis_Ababa")
    private val time = Instant.parse("2026-12-18T09:00:00Z").toEpochMilli()

    @Test fun recurringBillsKeepTheirBillingDayAfterShortMonths() {
        val bill = Bill(name = "Rent", amount = null, due = LocalDate.of(2027, 1, 31),
            repeat = BillRepeat.MONTHLY, reminderDays = 1, notified = true)
        val february = bill.markPaid()
        assertEquals(LocalDate.of(2027, 2, 28), february.due)
        assertEquals(LocalDate.of(2027, 3, 31), february.markPaid().due)
        assertFalse(february.notified)
        assertTrue(bill.copy(repeat = BillRepeat.ONCE).markPaid().paid)
        assertEquals(LocalDate.of(2027, 2, 7), bill.copy(repeat = BillRepeat.WEEKLY).markPaid().due)
    }

    @Test fun ussdNormalizesRecipientsAndRejectsInjectedDialCharacters() {
        assertEquals("*127*2*0912345678*500#", UssdRequest.prepare(UssdAction.SEND, "+251 912 345 678", "500.00")?.code)
        assertEquals("*127*2*0712345678*1.25#", UssdRequest.prepare(UssdAction.SEND, "251712345678", "1,25")?.code)
        assertEquals("*127*3*20#", UssdRequest.prepare(UssdAction.AIRTIME, amount = "20")?.code)
        assertEquals("*889#", UssdRequest.prepare(UssdAction.CBE_MOBILE)?.code)
        assertNull(UssdRequest.prepare(UssdAction.SEND, "0912345678#", "500"))
        assertNull(UssdRequest.prepare(UssdAction.MERCHANT, "123*5", "500"))
        assertNull(UssdRequest.prepare(UssdAction.AIRTIME, amount = "0"))
    }

    @Test fun receiptMustBeNewFromTheProviderWithMatchingAmountAndRecipient() {
        val session = UssdSession(UssdRequest.prepare(UssdAction.SEND, "0912345678", "500")!!, time, 7)
        val receipt = "You have transferred Birr 500 to Example (+251 912 345 678) at 18/12/2026 12:01:00. " +
            "Your current balance is ETB 1234. Your transaction number is TST012345678."
        val valid = SmsParser.parse(RawSms(8, "127", receipt, time + 60_000), zone)!!
        val other = SmsParser.parse(RawSms(9, "127", receipt.replace("912 345 678", "912 345 679"), time + 60_001), zone)!!
        assertEquals(valid, session.receipt(listOf(valid, other)))
        assertNull(session.receipt(listOf(valid.copy(sms = valid.sms.copy(id = 7)), other)))
        assertNull(session.receipt(listOf(valid.copy(sms = valid.sms.copy(receivedAt = session.expiresAt + 1)))))
        assertNull(session.receipt(listOf(valid, valid.copy(reference = "TST876543210", sms = valid.sms.copy(id = 10)))))
    }

    @Test fun separatingAReviewedPairCountsTheTwoEntriesAgain() {
        val bank = SmsParser.parse(RawSms(1, "CBE",
            "Your account 2****7351 has been debited with ETB 50. Your balance is ETB 450.", time), zone)!!
        val wallet = SmsParser.parse(RawSms(2, "127",
            "You have received ETB 50 by transaction number TST123456789 on 18/12/2026 12:00:01 from Commercial Bank of Ethiopia to your telebirr Account. Your current balance is ETB 50.",
            time + 1_000), zone)!!
        val entries = Ledger.build(listOf(bank, wallet)).values.flatMap { it.entries }
        val tracked = setOf(Accounts.TELEBIRR, "CBE:2-7351")
        val pair = Ledger.transferPairs(entries).single()
        assertEquals(entries.map { it.id }.toSet(), Ledger.internalIds(entries, tracked))
        assertTrue(Ledger.internalIds(entries, tracked, setOf(pair.id)).isEmpty())
        assertTrue(Ledger.internalIds(entries.filter { it.accountKey == Accounts.TELEBIRR },
            setOf(Accounts.TELEBIRR), pairs = listOf(pair)).isEmpty())
    }
}

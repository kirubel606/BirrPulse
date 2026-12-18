package com.mysuperapp.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDateTime
import java.time.ZoneId

/** Real message wordings, with names and numbers replaced. */
class SmsParserTest {
    private val zone = ZoneId.of("Africa/Addis_Ababa")
    /** Arrival time near the dates used in the samples (text dates far from arrival are ignored). */
    private val arrival = LocalDateTime.of(2026, 5, 12, 15, 40).atZone(zone).toInstant().toEpochMilli()
    private fun parse(body: String, sender: String = "CBE", receivedAt: Long = arrival) =
        SmsParser.parse(RawSms(1, sender, body, receivedAt), zone)!!

    private fun assertMoney(expected: String, actual: BigDecimal?) =
        assertEquals("expected $expected but was $actual", 0, BigDecimal(expected).compareTo(actual))

    @Test fun cbeDebit() {
        val p = parse("Dear Example Customer your Account 1*****7351 has been debited with ETB250.00 .Service charge of  ETB0 and VAT(15%) of ETB0.00 with a total of ETB250. Your Current Balance is ETB 10,214.77. Thank you for Banking with CBE! https://apps.cbe.com.et:100/?id=FTTEST00000101237351")
        assertEquals(Kind.CBE_DEBIT, p.kind)
        assertEquals("CBE:1-7351", p.accountKey)
        assertMoney("250", p.amount)
        assertMoney("0", p.fees)
        assertMoney("10214.77", p.balance)
        assertMoney("-250", p.claimedChange)
        assertEquals("FTTEST000001", p.reference)
    }

    @Test fun cbeCredit() {
        val p = parse("Dear Example Customer your Account 1*****7351 has been Credited with ETB 41,740.00. Your Current Balance is ETB 47,122.58 Thank you for Banking with CBE! https://apps.cbe.com.et:100/?id=FTTEST00000201237351")
        assertEquals(Kind.CBE_CREDIT, p.kind)
        assertEquals("CBE:1-7351", p.accountKey)
        assertMoney("41740", p.claimedChange)
        assertMoney("47122.58", p.balance)
        assertEquals("FTTEST000002", p.reference)
    }

    @Test fun cbeTransferUsesSenderAccountNotReceiver() {
        val p = parse("Dear Example Customer You have successfully transferred ETB 455.00 from account 1**7351 to account 1**6912 (Test Person Name). Service charge of ETB 0.50 and VAT(15%) of ETB 0.08 and Disaster Recovery(5%) of 0.03 with total of ETB 455.61. Your current balance is ETB 40,907.91. Thanks for Banking with CBE. https://mbreciept.cbe.com.et/v2-EXAMPLE1001  for feedback: https://example.invalid/feedback")
        assertEquals(Kind.CBE_TRANSFER, p.kind)
        assertEquals("CBE:1-7351", p.accountKey)
        assertEquals("Test Person Name (1**6912)", p.counterparty)
        assertMoney("455", p.amount)
        assertMoney("0.61", p.fees)
        assertMoney("-455.61", p.claimedChange)
        assertMoney("40907.91", p.balance)
        assertEquals("v2-EXAMPLE1001", p.reference)
    }

    @Test fun cbeDebitTransaction() {
        val p = parse("Dear Example Customer A debit transaction of ETB 369.00 has occurred on your account 1****7351. Service charge of ETB 10.00 and VAT(15%) of ETB 1.50 and Disaster Recovery(5%) of 0.50 with total of ETB 381.00. Your current balance is ETB 42,988.13. Thanks for Banking with CBE. https://mbreciept.cbe.com.et/v2-EXAMPLE1002  for feedback: https://example.invalid/feedback")
        assertEquals(Kind.CBE_DEBIT_TXN, p.kind)
        assertEquals("CBE:1-7351", p.accountKey)
        assertMoney("12.00", p.fees)
        assertMoney("-381", p.claimedChange)
        assertMoney("42988.13", p.balance)
    }

    @Test fun telebirrReceived() {
        val p = parse("Dear Example Customer \nYou have received ETB 40.00 from TEST SENDER(2519****1112)  on 12/05/2026 15:35:33. Your transaction number is TEST000001. Your current E-Money Account balance is ETB 567.10.\nThank you for using telebirr\nEthio telecom", sender = "127")
        assertEquals(Kind.TB_RECEIVED, p.kind)
        assertEquals(Accounts.TELEBIRR, p.accountKey)
        assertMoney("40", p.claimedChange)
        assertMoney("567.10", p.balance)
        assertEquals("TEST SENDER (2519****1112)", p.counterparty)
        assertEquals("TEST000001", p.reference)
        val expected = LocalDateTime.of(2026, 5, 12, 15, 35, 33).atZone(zone).toInstant().toEpochMilli()
        assertEquals(expected, p.occurredAt)
    }

    @Test fun telebirrTransfer() {
        val p = parse("Dear Example Customer \nYou have transferred ETB 165.00 to Test Receiver (2519****1113) on 12/05/2026 15:36:20. Your transaction number is TEST000002. The service fee is  ETB 1.74 and  15% VAT on the service fee is ETB 0.26. Your current E-Money Account  balance is ETB 400.10. To download your payment information please click this link: https://transactioninfo.ethiotelecom.et/receipt/TEST000002.\n\nThank you for using telebirr\nEthio telecom", sender = "127")
        assertEquals(Kind.TB_TRANSFER, p.kind)
        assertMoney("2.00", p.fees)
        assertMoney("-167.00", p.claimedChange)
        assertMoney("400.10", p.balance)
        assertEquals("Test Receiver (2519****1113)", p.counterparty)
        assertEquals("TEST000002", p.reference)
    }

    @Test fun unknownWordingWithBalanceIsKeptAsUnrecognized() {
        val p = parse("Dear Example Customer You bought airtime of ETB 50.00 for 2519****1111. Your current E-Money Account balance is ETB 350.10. Thank you for using telebirr", sender = "127")
        assertEquals(Kind.UNRECOGNIZED, p.kind)
        assertEquals(Accounts.TELEBIRR, p.accountKey)
        assertMoney("350.10", p.balance)
        assertNull(p.claimedChange)
    }

    @Test fun messageWithoutBalanceIsNotATransaction() {
        val p = parse("Pay your bills easily with telebirr! Dial *127#", sender = "127")
        assertEquals(Kind.OTHER, p.kind)
    }

    @Test fun phoneNumberSenderIsNeverTrusted() {
        val p = parse("Dear Example Customer your Account 1*****7351 has been Credited with ETB 50,000.00. Your Current Balance is ETB 99,000.00 Thank you for Banking with CBE!", sender = "+251911223344")
        assertEquals(Kind.UNTRUSTED_SENDER, p.kind)
        assertNull(p.accountKey)
    }

    @Test fun balancePhrasings() {
        fun bal(s: String) = SmsParser.findBalance(s)
        assertMoney("1234.50", bal("Your Current Balance is ETB 1,234.50."))
        assertMoney("10", bal("Available Balance: ETB 10"))
        assertMoney("567.10", bal("Your current E-Money Account balance is ETB 567.10."))
        assertMoney("99.99", bal("your balance is 99.99 Birr"))
        assertMoney("5", bal("Bal: Br 5"))
        assertMoney("300", bal("Previous balance ETB 500.00. New balance ETB 300.00"))
        assertNull(bal("Opening balance ETB 500.00"))
    }

    @Test fun unknownWordingGuessesAmountButDoesNotTrustIt() {
        val p = parse("Dear A ETB 200.00 has been withdrawn from your account 1****7351 at ATM. Available Balance: ETB 795.50 Thank you for Banking with CBE!")
        assertEquals(Kind.UNRECOGNIZED, p.kind)
        assertMoney("200", p.amount)
        assertEquals(Direction.OUT, p.direction)
        assertNull(p.claimedChange)
        assertEquals("CBE:1-7351", p.accountKey)
    }

    @Test fun isoDateInTelebirrText() {
        val received = LocalDateTime.of(2024, 12, 11, 18, 22, 40).atZone(zone).toInstant().toEpochMilli()
        val p = parse("Dear A, You have received ETB 500.00 by transaction number TEST000003 on 2024-12-11 18:22:26 from Commercial Bank of Ethiopia to your telebirr Account 251900000000 - A B. Your current balance is ETB 500.00. Thank you for using telebirr Ethio telecom", sender = "127", receivedAt = received)
        assertEquals(Kind.TB_FROM_BANK, p.kind)
        val expected = LocalDateTime.of(2024, 12, 11, 18, 22, 26).atZone(zone).toInstant().toEpochMilli()
        assertEquals(expected, p.occurredAt)
    }

    @Test fun wrongYearInTextFallsBackToArrivalTime() {
        val received = LocalDateTime.of(2024, 12, 11, 18, 22, 46).atZone(zone).toInstant().toEpochMilli()
        val p = parse("Dear A You have successfully withdraw ETB 100.00 from your sinq saving account on 2611-06-03 09:39:42. Your transaction number is TEST000004.Your current sinq saving balance is ETB 42,009.35. Thank you for using telebirr Ethio telecom in partnership with CBE", sender = "127", receivedAt = received)
        assertEquals(received, p.occurredAt)
        assertEquals(Accounts.TELEBIRR_SAVING, p.accountKey)
        assertMoney("42009.35", p.balance)
    }

    @Test fun savingWithdrawHasWalletAndSavingLegs() {
        val legs = SmsParser.parseAll(RawSms(1, "127", "Dear A, You have successfully Withdraw ETB 100.00 from your saving account on 11/12/2024 18:22:26. Your transaction number is TEST000005. Your current saving balance is ETB 42,009.35 and Your current e-money account balance is ETB 128.50. Thank you for using telebirr Ethio telecom", arrival), zone)
        assertEquals(listOf(Accounts.TELEBIRR, Accounts.TELEBIRR_SAVING), legs.map { it.accountKey })
        assertMoney("128.50", legs[0].balance)
        assertMoney("100", legs[0].claimedChange)
        assertMoney("42009.35", legs[1].balance)
        assertMoney("-100", legs[1].claimedChange)
    }

    @Test fun airtimeBalanceFromOtherShortCodeIsIgnored() {
        assertNull(SmsParser.parse(RawSms(1, "251994", "Dear Customer, Your prepaid account has been recharged successfully. Your balance is 50 Birr. Download and use telebirr SuperApp", arrival)))
    }

    @Test fun cbeTransferNewWording() {
        val p = parse("Dear A, You have transfered ETB 1,000.00 to Test Person on 12/05/2026 at 10:00:00 from your account 1*********7351. Your account has been debited with a S.charge of ETB 1.50 and VAT(15%) of ETB0.23 and Disaster Fund (5%) of ETB0.08, with a total of ETB 1001.81. Your Current Balance is ETB 20,000.00. Thank you for Banking with CBE!")
        assertEquals(Kind.CBE_TRANSFER_TO, p.kind)
        assertEquals("CBE:1-7351", p.accountKey)
        assertEquals("Test Person", p.counterparty)
        assertMoney("1.81", p.fees)
        assertMoney("-1001.81", p.claimedChange)
    }

    @Test fun cbeReceivedFromAccountIsOurAccountNotSenders() {
        val p = parse("Dear A B C You have received ETB 500.00 from account 1********8246 (Test Sender) to your account 1********7351. Your current balance is ETB 21,000.00. Thanks for Banking with CBE.")
        assertEquals(Kind.CBE_RECEIVED, p.kind)
        assertEquals("CBE:1-7351", p.accountKey)
        assertMoney("500", p.claimedChange)
    }

    @Test fun unrelatedSmsIsIgnored() {
        assertNull(SmsParser.parse(RawSms(1, "Friend", "See you at 5", 0L)))
    }
}

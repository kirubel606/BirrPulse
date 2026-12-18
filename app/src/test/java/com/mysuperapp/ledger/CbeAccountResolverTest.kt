package com.mysuperapp.ledger

import com.mysuperapp.parser.Kind
import com.mysuperapp.parser.RawSms
import com.mysuperapp.parser.SmsParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class CbeAccountResolverTest {
    private var nextId = 0L

    private fun sms(text: String, sender: String = "CBE") = (++nextId).let { id ->
        SmsParser.parse(RawSms(id, sender, "$text Thanks for banking with CBE.", id * 600_000L))!!
    }

    @Test fun fullAndMaskedNumbersShareTheSameBalanceHistory() {
        val opening = sms("Your account 2034567897351 has been credited with ETB 1000. Your balance is ETB 1000.")
        val sent = sms(
            "You have successfully transferred ETB 150 from account 2********7351 to account 3123456789123 (Recipient). Your balance is ETB 850.",
        )
        val received = sms(
            "You have received ETB 100 from account 3123456789123 (Sender) to your account 2***351. Your balance is ETB 950.",
        )

        val inbox = AccountResolver.resolveInbox(listOf(opening, sent, received))

        assertEquals("CBE:2-7351", inbox.primaryCbe)
        assertEquals("CBE:2-7351", inbox.mergedKeys["CBE:2-351"])
        assertEquals("Recipient (3********9123)", sent.counterparty)
        val ledgers = Ledger.build(inbox.messages)
        assertEquals(setOf("CBE:2-7351"), ledgers.keys)
        assertEquals(
            listOf(EntryStatus.OPENING, EntryStatus.VERIFIED, EntryStatus.VERIFIED),
            ledgers.getValue("CBE:2-7351").entries.map { it.status },
        )
    }

    @Test fun unfamiliarTransfersUseTheirDirectionBeforeInboxFrequency() {
        val secondary = sms("Your account 4****7890 has been credited with ETB 50. Your balance is ETB 50.")
        val incoming = sms("Received ETB 100 into CBE account number: 2****7351 from account 3****9123. Balance: ETB 100.")
        val outgoing = sms("You sent ETB 10. Transfer accounts: 2****7351 / 3****9123. Balance: ETB 90.")
        val incomingByPosition = sms("You received ETB 5. Transfer accounts: 3****9123 / 2****7351. Balance: ETB 95.")
        val senderOnly = sms("You received ETB 5 from account 4****7890. Balance: ETB 100.")
        val untrusted = sms("Your account 3****9123 has been credited with ETB 5. Balance: ETB 50.", "+251900000000")

        val inbox = AccountResolver.resolveInbox(listOf(secondary, incoming, outgoing, incomingByPosition, senderOnly, untrusted))

        assertEquals("CBE:2-7351", inbox.primaryCbe)
        assertEquals(listOf("CBE:4-7890", "CBE:2-7351", "CBE:2-7351", "CBE:2-7351", null, null),
            inbox.messages.map { it.accountKey })
        assertEquals(Kind.UNTRUSTED_SENDER, inbox.messages.last().kind)
        assertEquals(setOf("CBE:2-7351", "CBE:4-7890"), Ledger.build(inbox.messages).keys)
    }

    @Test fun tiesAndUnclearAccountMentionsDoNotInventAnOwner() {
        val first = sms("Your account 2****7351 has been credited with ETB 5. Balance: ETB 50.")
        val second = sms("Your account 4****7890 has been credited with ETB 10. Balance: ETB 100.")
        val ambiguous = sms("Balance update: ETB 55. Accounts: 2****7351 / 4****7890.")
        val urlOnly = sms("Balance update: ETB 99. Receipt at https://example.invalid/2****7351")

        val inbox = AccountResolver.resolveInbox(listOf(first, second, ambiguous, urlOnly))

        assertNull(inbox.primaryCbe)
        assertNull(inbox.messages[2].accountKey)
        assertNull(inbox.messages[3].accountKey)
        assertEquals(BigDecimal("50"), Ledger.build(inbox.messages).getValue("CBE:2-7351").latestBalance)
    }
}

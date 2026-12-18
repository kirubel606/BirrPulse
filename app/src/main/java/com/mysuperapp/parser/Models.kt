package com.mysuperapp.parser

import java.math.BigDecimal

enum class Bank(val label: String) { CBE("CBE"), TELEBIRR("telebirr") }

enum class Direction { IN, OUT }

/** One SMS as stored by the app. [id] is the app's own row id; [receivedAt] is epoch millis. */
data class RawSms(val id: Long, val sender: String, val body: String, val receivedAt: Long)

enum class Kind(val label: String, val recognized: Boolean = true) {
    // CBE
    CBE_DEBIT("Debit"),
    CBE_CREDIT("Credit"),
    CBE_TRANSFER("Transfer"),
    CBE_TRANSFER_TO("Transfer"),
    CBE_DEBIT_TXN("Debit transaction"),
    CBE_RECEIVED("Received"),
    CBE_LOAN("Loan disbursed"),

    // telebirr
    TB_RECEIVED("Received"),
    TB_FROM_BANK("From bank"),
    TB_TRANSFER("Sent"),
    TB_TO_BANK("To bank"),
    TB_PACKAGE("Package"),
    TB_AIRTIME("Airtime"),
    TB_MERCHANT("Payment"),
    TB_BILL("Bill payment"),
    TB_EDUCATION("Education payment"),
    TB_LOAN_FUND("Loan fund"),
    TB_CREDITED("Credited"),
    TB_SAVING_DEPOSIT("Moved to saving"),
    TB_SAVING_WITHDRAW("Moved from saving"),
    TB_ATM("ATM withdrawal"),
    TB_REVERSAL("Reversal"),
    TB_BALANCE_INFO("Balance check"),
    TB_CREDIT_USED("Endekise credit"),
    TB_CREDIT_REPAID("Credit repayment"),

    /** Bank message with a balance, but in a wording the parser does not know yet. */
    UNRECOGNIZED("Unrecognized format", recognized = false),

    /** Bank message that is not a transaction, or has no balance (ads, notices, failed requests). */
    OTHER("Not counted (no balance / info only)", recognized = false),

    /** Looks like a bank message but came from a phone number: likely a scam, never counted. */
    UNTRUSTED_SENDER("From a phone number (ignored)", recognized = false),
}

data class ParsedSms(
    val sms: RawSms,
    val bank: Bank,
    val kind: Kind,
    /** Own account this message is about, see [Accounts]. Null when it cannot be told safely. */
    val accountKey: String?,
    val direction: Direction? = null,
    /** Principal amount, without fees. */
    val amount: BigDecimal? = null,
    /** All charges: service fee, VAT, disaster levy. */
    val fees: BigDecimal = BigDecimal.ZERO,
    /** Total debited, when the SMS states it. */
    val total: BigDecimal? = null,
    /** Balance of [accountKey] after this transaction. */
    val balance: BigDecimal? = null,
    val counterparty: String? = null,
    val reference: String? = null,
    /** When it happened: the time in the SMS text if it has one, else when the SMS arrived. */
    val occurredAt: Long = sms.receivedAt,
    /**
     * True when the stated amount must not be trusted as the balance change (unknown wording,
     * loan/credit messages). The balance change is used; the amount only helps split out fees.
     */
    val amountIsGuess: Boolean = false,
    /** Possible own accounts in an unrecognized CBE message with no clear owner. */
    val accountCandidates: List<String> = emptyList(),
    /** For moves between own accounts (wallet <-> saving): the other account. */
    val transferAccount: String? = null,
    /** Recipient identifier when the provider includes it in the receipt. */
    val recipientId: String? = null,
) {
    /** Signed change to the balance this SMS claims; money out includes the fees. */
    val claimedChange: BigDecimal?
        get() {
            if (amountIsGuess) return null
            val a = amount ?: return null
            return when (direction) {
                Direction.IN -> a
                Direction.OUT -> (total ?: a.add(fees)).negate()
                null -> null
            }
        }

    /**
     * CBE sometimes prints a "total" that disagrees with amount + fees. When it does, the other
     * figure is a second candidate; the ledger keeps whichever matches the balance change.
     */
    val alternativeChange: BigDecimal?
        get() {
            if (amountIsGuess || direction != Direction.OUT) return null
            val a = amount ?: return null
            val t = total ?: return null
            val sum = a.add(fees)
            return if (sum.compareTo(t) != 0) sum.negate() else null
        }

    /** A message without a balance and without a trusted amount: can only explain a balance jump. */
    val isExplainer: Boolean get() = balance == null && amountIsGuess && amount != null && direction != null
}

object Accounts {
    const val TELEBIRR = "TELEBIRR"
    const val TELEBIRR_SAVING = "TELEBIRR_SAVING"
    const val TELEBIRR_SINQ = "TELEBIRR_SINQ"

    /**
     * CBE can show the full account number or mask it in different ways.
     * The key is the first digit + up to the last four visible digits; keys whose digits are a
     * suffix of each other are merged later by AccountResolver.
     */
    fun cbe(number: String) = "CBE:${number.first()}-${number.substringAfterLast('*').takeLast(4)}"

    fun isCbe(key: String) = key.startsWith("CBE:")
    fun cbeFirst(key: String) = key.substringAfter("CBE:").substringBefore('-')
    fun cbeTrailing(key: String) = key.substringAfter('-')

    fun label(key: String): String = when {
        key == TELEBIRR -> "telebirr wallet"
        key == TELEBIRR_SAVING -> "telebirr saving"
        key == TELEBIRR_SINQ -> "Sinq saving (telebirr)"
        isCbe(key) -> "CBE ••" + cbeTrailing(key)
        else -> key
    }
}

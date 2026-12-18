package com.mysuperapp.ledger

import com.mysuperapp.parser.Accounts
import com.mysuperapp.parser.Direction
import com.mysuperapp.parser.Kind
import com.mysuperapp.parser.ParsedSms
import java.math.BigDecimal

enum class EntryStatus(val label: String) {
    VERIFIED("Matches the balance change"),
    OPENING("First message for this account, nothing to compare with yet"),
    DERIVED("Amount worked out from the balance change; fees = balance drop − amount in text"),
    PARTLY_EXPLAINED("Amount from the SMS; the balance moved more than this (see the gap entry)"),
    UNCHECKED("SMS had no balance, so it could not be verified"),
    GAP("Balance changed with no SMS explaining it (missing or deleted SMS?)"),
    INTEREST("Saving interest (added with no SMS)"),
}

data class Entry(
    val id: String,
    val accountKey: String,
    val time: Long,
    /** Signed change to the balance. Money out includes fees. */
    val change: BigDecimal,
    val fees: BigDecimal,
    val balanceAfter: BigDecimal?,
    val status: EntryStatus,
    /** The SMS behind this entry; null for GAP entries. */
    val sms: ParsedSms?,
    val categoryOverride: String? = null,
) {
    /** Other own account for wallet <-> saving moves. */
    val transferAccount: String? get() = sms?.transferAccount
}

data class AccountLedger(
    val accountKey: String,
    val entries: List<Entry>,
    val latestBalance: BigDecimal?,
    val latestBalanceAt: Long?,
)

/**
 * Builds each account's history using the balance in every SMS as the source of truth.
 *
 * For consecutive messages, money in/out = new balance − previous balance. The amount the SMS
 * states is checked against that; any difference becomes a GAP entry (or is attributed to a nearby
 * credit/repayment message), so period totals always add up to the real balance movement.
 */
object Ledger {
    private val TOLERANCE = BigDecimal("0.01")
    private const val REORDER_WINDOW_MS = 15 * 60_000L
    private const val REORDER_LOOKAHEAD = 6
    private const val EXPLAIN_WINDOW_MS = 10 * 60_000L

    fun build(messages: List<ParsedSms>): Map<String, AccountLedger> =
        messages
            .filter { it.accountKey != null && (it.balance != null || it.claimedChange != null || it.isExplainer) }
            .groupBy { it.accountKey!! }
            .mapValues { (key, msgs) -> buildAccount(key, msgs) }

    /** The same SMS can be stored twice (e.g. restored inbox); the bank reference identifies it. */
    internal fun dedupe(msgs: List<ParsedSms>): List<ParsedSms> {
        val seen = HashSet<String>()
        val kept = ArrayList<ParsedSms>(msgs.size)
        for (m in msgs) {
            if (!seen.add(m.reference?.let { "ref:$it:${m.kind}" } ?: "body:${m.sms.body.trim()}@${m.occurredAt / 120_000}")) continue
            // Same move reported by two SMS (telebirr + Sinq copy): same kind, amount and balance, minutes apart.
            val twin = kept.asReversed().takeWhile { m.occurredAt - it.occurredAt <= DUPLICATE_WINDOW_MS }.any {
                it.kind == m.kind && it.sms.id != m.sms.id && same(it.balance, m.balance) &&
                    same(it.amount, m.amount) && it.direction == m.direction
            }
            if (!twin) kept += m
        }
        return kept
    }

    private const val DUPLICATE_WINDOW_MS = 10 * 60_000L

    private fun same(a: BigDecimal?, b: BigDecimal?) = a != null && b != null && a.compareTo(b) == 0

    private fun buildAccount(key: String, msgs: List<ParsedSms>): AccountLedger {
        val all = dedupe(msgs.sortedWith(compareBy({ it.occurredAt }, { it.sms.id })))
        val explainers = all.filter { it.isExplainer }.toMutableList()
        val pending = all.filterNot { it.isExplainer }.toMutableList()
        val entries = ArrayList<Entry>(pending.size + 8)
        var balance: BigDecimal? = null
        var balanceAt: Long? = null

        fun id(m: ParsedSms) = "sms:${m.sms.id}:$key"

        while (pending.isNotEmpty()) {
            val m = pending.removeAt(pickNext(pending, balance))
            val claimed = m.claimedChange
            val prev = balance

            if (m.balance != null) {
                when {
                    prev == null ->
                        entries += Entry(id(m), key, m.occurredAt, claimed ?: BigDecimal.ZERO, m.fees, m.balance,
                            EntryStatus.OPENING, m)

                    claimed == null -> {
                        val delta = m.balance - prev
                        entries += Entry(id(m), key, m.occurredAt, delta, feesFromBalance(m, delta), m.balance,
                            EntryStatus.DERIVED, m)
                    }

                    close(m.balance - prev, claimed) ->
                        entries += Entry(id(m), key, m.occurredAt, claimed, m.fees, m.balance, EntryStatus.VERIFIED, m)

                    m.alternativeChange != null && close(m.balance - prev, m.alternativeChange!!) ->
                        entries += Entry(id(m), key, m.occurredAt, m.alternativeChange!!, m.fees, m.balance,
                            EntryStatus.VERIFIED, m)

                    else -> {
                        val gap = (m.balance - prev) - claimed
                        if (isInterest(key, gap, prev)) {
                            entries += Entry("interest:${m.sms.id}:$key", key, m.occurredAt - 1, gap, BigDecimal.ZERO,
                                prev + gap, EntryStatus.INTEREST, null)
                            entries += Entry(id(m), key, m.occurredAt, claimed, m.fees, m.balance, EntryStatus.VERIFIED, m)
                            balance = m.balance
                            balanceAt = m.occurredAt
                            continue
                        }
                        val explainer = takeExplainer(explainers, m.occurredAt, gap)
                        entries += if (explainer != null) {
                            Entry(id(explainer), key, minOf(explainer.occurredAt, m.occurredAt - 1), gap,
                                BigDecimal.ZERO, prev + gap, EntryStatus.DERIVED, explainer)
                        } else {
                            Entry("gap:${m.sms.id}:$key", key, m.occurredAt - 1, gap, BigDecimal.ZERO, prev + gap,
                                EntryStatus.GAP, null)
                        }
                        entries += Entry(id(m), key, m.occurredAt, claimed, m.fees, m.balance,
                            if (explainer != null) EntryStatus.VERIFIED else EntryStatus.PARTLY_EXPLAINED, m)
                    }
                }
                balance = m.balance
                balanceAt = m.occurredAt
            } else if (claimed != null) {
                val after = prev?.plus(claimed)
                entries += Entry(id(m), key, m.occurredAt, claimed, m.fees, after, EntryStatus.UNCHECKED, m)
                if (after != null) {
                    balance = after
                    balanceAt = m.occurredAt
                }
            }
        }
        return AccountLedger(key, entries, balance, balanceAt)
    }

    /** A credit/repayment message close in time, in the direction of the unexplained change. */
    private fun takeExplainer(explainers: MutableList<ParsedSms>, time: Long, gap: BigDecimal): ParsedSms? {
        val want = if (gap.signum() > 0) Direction.IN else Direction.OUT
        val i = explainers.indexOfFirst { it.direction == want && kotlin.math.abs(it.occurredAt - time) <= EXPLAIN_WINDOW_MS }
        return if (i >= 0) explainers.removeAt(i) else null
    }

    /**
     * SMS can arrive out of order (several transactions in the same minute). If the next message
     * does not fit the balance chain but one a few minutes later does (directly, or after a
     * message without balance), take that one first.
     */
    private fun pickNext(pending: List<ParsedSms>, balance: BigDecimal?): Int {
        if (balance == null || fits(balance, pending[0])) return 0
        val head = pending[0]
        val window = (1 until minOf(pending.size, REORDER_LOOKAHEAD + 1))
            .takeWhile { pending[it].occurredAt - head.occurredAt <= REORDER_WINDOW_MS }
        window.firstOrNull { fits(balance, pending[it]) }?.let { return it }
        if (head.balance != null) {
            window.firstOrNull { i ->
                val c = pending[i].claimedChange
                pending[i].balance == null && c != null && fits(balance + c, head)
            }?.let { return it }
        }
        return 0
    }

    private fun fits(balance: BigDecimal, m: ParsedSms): Boolean {
        val b = m.balance ?: return false
        val c = m.claimedChange ?: return false
        return close(b - balance, c) || m.alternativeChange?.let { close(b - balance, it) } == true
    }

    /** Saving accounts earn interest with no SMS: a small rise before the next saving message. */
    private fun isInterest(key: String, gap: BigDecimal, prev: BigDecimal): Boolean =
        key == Accounts.TELEBIRR_SAVING && gap.signum() > 0 &&
            gap <= prev.abs().multiply(BigDecimal("0.03")).add(BigDecimal.ONE)

    private fun close(a: BigDecimal, b: BigDecimal) = (a - b).abs() <= TOLERANCE

    /**
     * Unknown wording: the balance went down by more than the amount mentioned in the text.
     * The difference is the deduction (service charge, VAT, levy), if it is a plausible size.
     */
    internal fun feesFromBalance(m: ParsedSms, delta: BigDecimal): BigDecimal {
        val amount = m.amount ?: return BigDecimal.ZERO
        if (m.direction != Direction.OUT || delta.signum() >= 0) return BigDecimal.ZERO
        val diff = delta.negate() - amount
        val limit = maxOf(BigDecimal(100), amount.multiply(BigDecimal("0.05")))
        return if (diff.signum() >= 0 && diff <= limit) diff else BigDecimal.ZERO
    }

    private const val CBE_NAME = "commercial bank of ethiopia"
    private const val PAIR_WINDOW_MS = 30 * 60_000L

    data class TransferPair(val wallet: Entry, val bank: Entry) {
        val id: String get() = "transfer:${wallet.sms!!.sms.id}:${bank.sms!!.sms.id}"
    }

    /**
     * Entries that only move money between two of the user's tracked accounts: wallet <-> saving,
     * and CBE <-> telebirr (matched by amount and time). They are left out of money in/out.
     */
    fun internalIds(
        entries: List<Entry>, tracked: Set<String>, separate: Set<String> = emptySet(),
        pairs: List<TransferPair> = transferPairs(entries),
    ): Set<String> {
        val out = entries.filter { it.transferAccount != null && it.transferAccount in tracked }
            .mapTo(HashSet()) { it.id }
        for ((wallet, bank) in pairs.filter { it.id !in separate && it.wallet.accountKey in tracked && it.bank.accountKey in tracked }) {
            out += wallet.id
            out += bank.id
        }
        return out
    }

    fun transferPairs(entries: List<Entry>): List<TransferPair> {
        val cbe = entries.filter { Accounts.isCbe(it.accountKey) && it.sms != null }.toMutableList()
        if (cbe.isEmpty()) return emptyList()
        val pairs = ArrayList<TransferPair>()
        for (e in entries.sortedWith(compareBy({ it.time }, { it.id }))) {
            val s = e.sms ?: continue
            if (e.change.signum() == 0) continue
            if (s.kind != Kind.TB_FROM_BANK && s.kind != Kind.TB_TO_BANK) continue
            if (s.counterparty?.lowercase()?.contains(CBE_NAME) != true) continue
            val amount = s.amount ?: continue
            val match = cbe.asSequence().filter { c ->
                kotlin.math.abs(c.time - e.time) <= PAIR_WINDOW_MS &&
                    c.change.signum() == -e.change.signum() && c.sms?.amount?.compareTo(amount) == 0
            }.minWithOrNull(compareBy({ kotlin.math.abs(it.time - e.time) }, { it.id })) ?: continue
            pairs += TransferPair(e, match)
            cbe.remove(match)
        }
        return pairs
    }
}

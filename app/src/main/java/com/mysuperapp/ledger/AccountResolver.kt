package com.mysuperapp.ledger

import com.mysuperapp.parser.Accounts
import com.mysuperapp.parser.Bank
import com.mysuperapp.parser.Kind
import com.mysuperapp.parser.ParsedSms

/**
 * Resolves account masks and ranks CBE accounts by messages that identify the user's side.
 * Ambiguous messages can match a known account but never establish a new one.
 */
object AccountResolver {

    data class Inbox(
        val messages: List<ParsedSms>,
        val primaryCbe: String?,
        val mergedKeys: Map<String, String>,
    )

    fun resolve(parsed: List<ParsedSms>, aliases: Map<String, String> = emptyMap()): List<ParsedSms> =
        resolveInbox(parsed, aliases).messages

    fun resolveInbox(parsed: List<ParsedSms>, aliases: Map<String, String> = emptyMap()): Inbox {
        val owned = parsed.filter { it.kind != Kind.OTHER && it.accountKey != null }
        val autoMerge = suffixMerges(owned.mapNotNull { it.accountKey }.toSet())
        fun canon(key: String): String {
            var k = key
            val seen = HashSet<String>()
            while (seen.add(k)) k = aliases[k] ?: autoMerge[k] ?: break
            return k
        }
        val mentions = owned.filter { it.bank == Bank.CBE }
            .groupBy { canon(it.accountKey!!) }
            .mapValues { (_, messages) -> Ledger.dedupe(messages.sortedBy { it.occurredAt }).size }
        val mostMentions = mentions.values.maxOrNull()
        val primary = mentions.filterValues { it == mostMentions }.keys.singleOrNull()
        val knownCbe = mentions.keys.toList()

        val resolved = parsed.map { p ->
            when {
                p.accountKey != null -> p.copy(accountKey = canon(p.accountKey))
                p.kind == Kind.UNRECOGNIZED && p.bank == Bank.CBE -> {
                    val matches = p.accountCandidates.mapNotNull { match(canon(it), knownCbe) }.distinct()
                    p.copy(accountKey = matches.singleOrNull())
                }
                else -> p
            }
        }
        return Inbox(resolved, primary, (autoMerge.keys + aliases.keys).associateWith(::canon))
    }

    /** Maps a shorter key to the single longer key it is a suffix of (same first digit). */
    internal fun suffixMerges(keys: Set<String>): Map<String, String> {
        val cbe = keys.filter { Accounts.isCbe(it) }
        val out = HashMap<String, String>()
        for (k in cbe) {
            val first = Accounts.cbeFirst(k)
            val digits = Accounts.cbeTrailing(k)
            val longer = cbe.filter { o ->
                o != k && Accounts.cbeFirst(o) == first &&
                    Accounts.cbeTrailing(o).length > digits.length && Accounts.cbeTrailing(o).endsWith(digits)
            }
            if (longer.size == 1) out[k] = longer[0]
        }
        return out
    }

    private fun match(candidate: String, proven: List<String>): String? {
        if (candidate in proven) return candidate
        val first = Accounts.cbeFirst(candidate)
        val digits = Accounts.cbeTrailing(candidate)
        return proven.filter { p ->
            Accounts.cbeFirst(p) == first &&
                (Accounts.cbeTrailing(p).endsWith(digits) || digits.endsWith(Accounts.cbeTrailing(p)))
        }.singleOrNull()
    }
}

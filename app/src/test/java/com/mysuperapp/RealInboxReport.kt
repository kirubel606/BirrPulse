package com.mysuperapp

import com.mysuperapp.ledger.AccountResolver
import com.mysuperapp.ledger.EntryStatus
import com.mysuperapp.ledger.Ledger
import com.mysuperapp.ledger.Totals
import com.mysuperapp.parser.Accounts
import com.mysuperapp.parser.Kind
import com.mysuperapp.parser.RawSms
import com.mysuperapp.parser.SmsParser
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.time.Instant
import java.time.ZoneId

/**
 * Developer check against a real inbox export (never committed). Runs only when the env var
 * INBOX_TSV points to a file of "id \t sender \t receivedAt \t body" lines; writes a report
 * next to it with masked text only.
 */
class RealInboxReport {
    @Test fun report() {
        val path = System.getenv("INBOX_TSV")
        assumeTrue("INBOX_TSV not set", path != null && File(path).exists())
        val zone = ZoneId.of("Africa/Addis_Ababa")
        val raw = File(path!!).readLines().mapNotNull { line ->
            val p = line.split('\t', limit = 4)
            if (p.size < 4) null
            else RawSms(p[0].toLong(), p[1], p[3].replace("\\n", "\n").replace("\\\\", "\\"), p[2].toLong())
        }
        val parsed = AccountResolver.resolve(raw.flatMap { SmsParser.parseAll(it, zone) })
        val ledgers = Ledger.build(parsed)
        val out = StringBuilder()
        out.appendLine("messages: ${raw.size}, parsed legs: ${parsed.size}")
        out.appendLine("\nkinds:")
        parsed.groupingBy { it.kind }.eachCount().entries.sortedByDescending { it.value }
            .forEach { out.appendLine("  ${it.key}: ${it.value}") }
        out.appendLine("\naccounts: ${ledgers.keys.map(Accounts::label)}")
        for ((key, l) in ledgers) {
            val byStatus = l.entries.groupingBy { it.status }.eachCount()
            val t = Totals.of(l.entries)
            out.appendLine("\n== ${Accounts.label(key)}: ${l.entries.size} entries, latest balance ${l.latestBalance}")
            out.appendLine("   status: $byStatus")
            out.appendLine("   in ${t.moneyIn}  out ${t.moneyOut}  fees ${t.fees}  unexplained ${t.unexplained} in ${t.gapCount} gaps")
            l.entries.filter { it.status == EntryStatus.GAP }.sortedByDescending { it.change.abs() }.take(12).forEach { g ->
                val idx = l.entries.indexOf(g)
                val next = l.entries.getOrNull(idx + 1)?.sms
                out.appendLine("   GAP ${g.change} at ${Instant.ofEpochMilli(g.time).atZone(zone)} before: " +
                    "${next?.kind} ${mask(next?.sms?.body ?: "").take(140)}")
            }
        }
        out.appendLine("\nunrecognized (masked):")
        parsed.filter { it.kind == Kind.UNRECOGNIZED }.groupBy { it.sms.sender + " | " + mask(it.sms.body).take(150) }
            .entries.sortedByDescending { it.value.size }.forEach { out.appendLine("  [${it.value.size}] ${it.key}") }
        out.appendLine("\nOTHER from 127/CBE (masked):")
        parsed.filter { it.kind == Kind.OTHER }.groupBy { it.sms.sender + " | " + mask(it.sms.body).take(110) }
            .entries.sortedByDescending { it.value.size }.take(25).forEach { out.appendLine("  [${it.value.size}] ${it.key}") }
        File(File(path).parentFile, "report.txt").writeText(out.toString())
    }

    private fun mask(s: String) = s.replace(Regex("""https?://\S+"""), "URL")
        .replace(Regex("""\b(?=[A-Za-z]*\d)[A-Za-z0-9*]+\b"""), "#")
        .replace(Regex("""\b[A-Z][A-Za-z'’]+(?:\s+[A-Z][A-Za-z'’]+)+"""), "NAME")
        .replace(Regex("""#(?:[\s#,.*]*#)?"""), "#").replace(Regex("""\s+"""), " ")
}

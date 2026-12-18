package com.mysuperapp.advisor

import com.mysuperapp.data.Goal
import com.mysuperapp.ledger.Entry
import com.mysuperapp.ledger.EntryStatus
import com.mysuperapp.ledger.Totals
import com.mysuperapp.ledger.monthly
import com.mysuperapp.ui.categoryOf
import com.mysuperapp.ui.cleanName
import com.mysuperapp.ui.entryTitle
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class AccountSnapshot(val key: String, val label: String, val balance: BigDecimal?, val balanceAt: Long?)

/** A function the adviser model may call. Types use Gemini's schema names (STRING, NUMBER, INTEGER). */
data class ToolDecl(val name: String, val description: String, val params: Map<String, Param>, val required: List<String> = emptyList())
data class Param(val type: String, val description: String, val enum: List<String>? = null)

/**
 * The adviser's window onto the user's money: summaries, categories, transaction search and goals,
 * computed on the phone from the parsed ledger. Names of people are only shared when [shareNames] is on.
 */
class FinanceTools(
    entries: List<Entry>,
    private val internal: Set<String>,
    private val accounts: List<AccountSnapshot>,
    private val goals: List<Goal>,
    private val shareNames: Boolean,
    private val today: LocalDate = LocalDate.now(),
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val onAddGoal: ((title: String, amount: BigDecimal, deadline: LocalDate?, note: String) -> Goal)? = null,
) {
    private val entries = entries.filter { it.change.signum() != 0 }.sortedByDescending { it.time }

    private data class Range(val label: String, val from: Long, val to: Long) {
        fun has(t: Long) = t in from until to
    }

    val declarations: List<ToolDecl> = listOf(
        ToolDecl(
            "get_summary",
            "Money in, money out, net, fees and a month-by-month breakdown for a period. Transfers between the " +
                "user's own accounts are excluded from in/out.",
            mapOf("period" to periodParam),
        ),
        ToolDecl(
            "get_spending_categories",
            "Outflows for a period grouped by category (airtime, merchant payments, sent to people, cash/ATM, bills…).",
            mapOf("period" to periodParam),
        ),
        ToolDecl(
            "get_top_counterparties",
            "Who the user received the most money from, or sent the most money to, in a period.",
            mapOf(
                "period" to periodParam,
                "direction" to Param("STRING", "in = received from, out = sent to", listOf("in", "out")),
                "limit" to Param("INTEGER", "How many (default 10, max 25)"),
            ),
            listOf("direction"),
        ),
        ToolDecl(
            "search_transactions",
            "List individual transactions, newest first, filtered by period, direction, text (name, type, " +
                "category) and amount range.",
            mapOf(
                "period" to periodParam,
                "direction" to Param("STRING", "in, out or any", listOf("in", "out", "any")),
                "text" to Param("STRING", "Optional text to match in the description, type or category"),
                "min_amount" to Param("NUMBER", "Optional minimum absolute amount in ETB"),
                "max_amount" to Param("NUMBER", "Optional maximum absolute amount in ETB"),
                "limit" to Param("INTEGER", "How many (default 20, max 60)"),
            ),
        ),
        ToolDecl(
            "get_goals",
            "The user's financial goals (open and achieved) with amounts, deadlines and the monthly saving needed.",
            emptyMap(),
        ),
        ToolDecl(
            "add_goal",
            "Create a new financial goal for the user. Only call this when the user clearly asks you to add or save a goal.",
            mapOf(
                "title" to Param("STRING", "Short name, e.g. 'New laptop'"),
                "amount" to Param("NUMBER", "Target amount in ETB"),
                "deadline" to Param("STRING", "Optional target date, YYYY-MM-DD"),
                "note" to Param("STRING", "Optional note"),
            ),
            listOf("title", "amount"),
        ),
    )

    /** Runs a tool; returns plain Maps/Lists/Strings for JSON encoding. */
    fun call(name: String, args: Map<String, Any?>): Any = when (name) {
        "get_summary" -> summary(range(args["period"]))
        "get_spending_categories" -> categories(range(args["period"]))
        "get_top_counterparties" -> counterparties(range(args["period"]), args["direction"] == "in", int(args["limit"], 10, 25))
        "search_transactions" -> search(
            range(args["period"] ?: "all_time"), args["direction"] as? String, args["text"] as? String,
            num(args["min_amount"]), num(args["max_amount"]), int(args["limit"], 20, 60),
        )
        "get_goals" -> goalsInfo()
        "add_goal" -> addGoal(args)
        else -> mapOf("error" to "Unknown tool $name")
    }

    /** Short snapshot put into the system prompt so simple questions need no tool call. */
    fun contextSummary(): String = buildString {
        appendLine("Today: $today (Ethiopia uses ETB, amounts below are in ETB).")
        appendLine("Tracked accounts and latest balances from bank SMS:")
        accounts.forEach { a ->
            appendLine("- ${a.label}: ${a.balance?.let(::money) ?: "unknown"}" +
                (a.balanceAt?.let { " (as of ${date(it)})" } ?: ""))
        }
        appendLine("Total balance: ${money(accounts.mapNotNull { it.balance }.fold(BigDecimal.ZERO, BigDecimal::add))}")
        val year = range("this_year")
        val t = totals(year)
        appendLine("This year so far: in ${money(t.moneyIn)}, out ${money(t.moneyOut)}, net ${money(t.net)}, fees ${money(t.fees)}, ${t.count} transactions.")
        val avg = recentMonthlyAverage()
        appendLine("Average of the last 3 full months: in ${money(avg.first)}/month, out ${money(avg.second)}/month, net ${money(avg.first - avg.second)}/month.")
        // Recent months and top categories up front, so most questions need no tool call
        // (free AI tiers allow only a few requests per minute).
        val start = YearMonth.from(today).minusMonths(5).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val recent = monthly(entries.filter { it.time >= start }, internal, zone)
        if (recent.isNotEmpty()) {
            appendLine("Last 6 months (month: in / out / net / fees):")
            recent.forEach { (m, mt) -> appendLine("- $m: ${money(mt.moneyIn)} / ${money(mt.moneyOut)} / ${money(mt.net)} / ${money(mt.fees)}") }
        }
        @Suppress("UNCHECKED_CAST")
        val cats = (categories(year)["categories"] as List<Map<String, Any?>>).take(6)
        if (cats.isNotEmpty()) {
            appendLine("Top spending categories this year:")
            cats.forEach { appendLine("- ${it["category"]}: ${it["amount"]} (${it["share_percent"]}%, ${it["count"]} payments)") }
        }
        val history = entries.lastOrNull()?.let { date(it.time) }
        appendLine("SMS history starts: ${history ?: "no data"}.")
        val open = goals.filter { !it.done }
        if (open.isEmpty()) appendLine("Open goals: none yet.")
        else {
            appendLine("Open goals:")
            open.forEach { g -> appendLine("- ${g.title}: ${money(g.amount)}" + (g.deadline?.let { " by $it" } ?: "")) }
        }
        val achieved = goals.count { it.done }
        if (achieved > 0) appendLine("Goals already achieved: $achieved.")
        if (!shareNames) appendLine("Names of people and merchants are hidden by the user's privacy setting.")
    }

    // ---------------------------------------------------------------- tools

    private fun inRange(r: Range) = entries.filter { r.has(it.time) }
    private fun totals(r: Range) = Totals.of(inRange(r), internal)

    private fun summary(r: Range): Map<String, Any?> {
        val list = inRange(r)
        val t = Totals.of(list, internal)
        val months = monthly(list, internal, zone).take(24).map { (m, mt) ->
            mapOf("month" to m.toString(), "in" to money(mt.moneyIn), "out" to money(mt.moneyOut), "net" to money(mt.net), "fees" to money(mt.fees))
        }
        return mapOf(
            "period" to r.label, "money_in" to money(t.moneyIn), "money_out" to money(t.moneyOut), "net" to money(t.net),
            "fees" to money(t.fees), "transactions" to t.count,
            "moved_between_own_accounts" to money(t.movedBetweenOwn),
            "unexplained_changes_without_sms" to mapOf("count" to t.gapCount, "amount" to money(t.unexplained)),
            "months" to months,
        )
    }

    private fun categories(r: Range): Map<String, Any?> {
        val outs = inRange(r).filter { it.change.signum() < 0 && it.id !in internal }
        val total = outs.fold(BigDecimal.ZERO) { a, e -> a - e.change }
        val rows = outs.groupBy { categoryOf(it) }.map { (cat, es) ->
            val sum = es.fold(BigDecimal.ZERO) { a, e -> a - e.change }
            mapOf("category" to cat, "amount" to money(sum), "count" to es.size, "share_percent" to pct(sum, total))
        }.sortedByDescending { (it["amount"] as String).toBigDecimal() }
        return mapOf("period" to r.label, "total_out" to money(total), "categories" to rows)
    }

    private fun counterparties(r: Range, incoming: Boolean, limit: Int): Map<String, Any?> {
        if (!shareNames) return mapOf("note" to "The user has hidden names of people and merchants. Use categories instead.")
        val list = inRange(r).filter { (if (incoming) it.change.signum() > 0 else it.change.signum() < 0) && it.id !in internal }
            .filter { it.sms?.counterparty != null }
        val rows = list.groupBy { cleanName(it.sms!!.counterparty!!).lowercase() }.map { (_, es) ->
            val sum = es.fold(BigDecimal.ZERO) { a, e -> a + e.change.abs() }
            mapOf("name" to entryTitle(es.first()), "amount" to money(sum), "count" to es.size, "last" to date(es.maxOf { it.time }))
        }.sortedByDescending { (it["amount"] as String).toBigDecimal() }.take(limit)
        return mapOf("period" to r.label, "direction" to if (incoming) "received from" else "sent to", "counterparties" to rows)
    }

    private fun search(r: Range, direction: String?, text: String?, min: BigDecimal?, max: BigDecimal?, limit: Int): Map<String, Any?> {
        val q = text?.trim()?.lowercase().orEmpty()
        val list = inRange(r).filter { e ->
            val abs = e.change.abs()
            (direction != "in" || e.change.signum() > 0) && (direction != "out" || e.change.signum() < 0) &&
                (min == null || abs >= min) && (max == null || abs <= max) &&
                (q.isEmpty() || describe(e).lowercase().contains(q) || categoryOf(e).lowercase().contains(q) ||
                    (e.sms?.kind?.label?.lowercase()?.contains(q) == true))
        }
        return mapOf(
            "period" to r.label, "matches" to list.size,
            "transactions" to list.take(limit).map { e ->
                mapOf(
                    "date" to date(e.time), "account" to accounts.firstOrNull { it.key == e.accountKey }?.label,
                    "amount" to money(e.change), "fees" to money(e.fees), "description" to describe(e),
                    "category" to if (e.change.signum() < 0) categoryOf(e) else "income",
                    "own_transfer" to (e.id in internal), "no_sms" to (e.status == EntryStatus.GAP),
                )
            },
        )
    }

    private fun goalsInfo(): Map<String, Any?> {
        val avg = recentMonthlyAverage()
        val pace = avg.first - avg.second
        return mapOf(
            "average_net_saving_per_month" to money(pace),
            "total_balance" to money(accounts.mapNotNull { it.balance }.fold(BigDecimal.ZERO, BigDecimal::add)),
            "goals" to goals.map { g ->
                val monthsLeft = g.deadline?.let { ChronoUnit.MONTHS.between(YearMonth.from(today), YearMonth.from(it)).coerceAtLeast(0) }
                mapOf(
                    "title" to g.title, "amount" to money(g.amount), "deadline" to g.deadline?.toString(),
                    "status" to if (g.done) "achieved on ${date(g.doneAt!!)}" else "open",
                    "months_left" to monthsLeft,
                    "needed_per_month" to if (!g.done && monthsLeft != null && monthsLeft > 0)
                        money(g.amount.divide(BigDecimal(monthsLeft), 2, RoundingMode.HALF_UP)) else null,
                    "note" to g.note.ifBlank { null },
                )
            },
        )
    }

    private fun addGoal(args: Map<String, Any?>): Map<String, Any?> {
        val add = onAddGoal ?: return mapOf("error" to "Adding goals is not available.")
        val title = (args["title"] as? String)?.trim().orEmpty()
        val amount = num(args["amount"])
        if (title.isEmpty() || amount == null || amount.signum() <= 0) return mapOf("error" to "title and a positive amount are required")
        val deadline = (args["deadline"] as? String)?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
        val g = add(title, amount.setScale(2, RoundingMode.HALF_UP), deadline, (args["note"] as? String).orEmpty())
        return mapOf("added" to true, "title" to g.title, "amount" to money(g.amount), "deadline" to g.deadline?.toString())
    }

    // ---------------------------------------------------------------- helpers

    /** Average monthly (in, out) over the last 3 complete months. */
    private fun recentMonthlyAverage(): Pair<BigDecimal, BigDecimal> {
        val start = YearMonth.from(today).minusMonths(3).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val end = YearMonth.from(today).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val t = Totals.of(entries.filter { it.time in start until end }, internal)
        val three = BigDecimal(3)
        return t.moneyIn.divide(three, 2, RoundingMode.HALF_UP) to t.moneyOut.divide(three, 2, RoundingMode.HALF_UP)
    }

    private fun describe(e: Entry): String =
        if (shareNames || e.sms?.counterparty == null) entryTitle(e) else e.sms!!.kind.label

    private fun range(p: Any?): Range {
        val s = (p as? String)?.trim()?.lowercase().orEmpty().ifEmpty { "this_year" }
        fun ms(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()
        val tomorrow = ms(today.plusDays(1))
        return when {
            s == "all_time" -> Range("all time", Long.MIN_VALUE, Long.MAX_VALUE)
            s == "last_year" -> Range("${today.year - 1}", ms(LocalDate.of(today.year - 1, 1, 1)), ms(LocalDate.of(today.year, 1, 1)))
            s == "this_month" -> Range(YearMonth.from(today).toString(), ms(today.withDayOfMonth(1)), tomorrow)
            s == "last_month" -> YearMonth.from(today).minusMonths(1).let { Range(it.toString(), ms(it.atDay(1)), ms(it.plusMonths(1).atDay(1))) }
            s == "last_30_days" -> Range("last 30 days", ms(today.minusDays(29)), tomorrow)
            s == "last_90_days" -> Range("last 90 days", ms(today.minusDays(89)), tomorrow)
            s == "last_12_months" -> Range("last 12 months", ms(today.minusMonths(12).plusDays(1)), tomorrow)
            Regex("""\d{4}""").matches(s) -> s.toInt().let { y -> Range("$y", ms(LocalDate.of(y, 1, 1)), ms(LocalDate.of(y + 1, 1, 1))) }
            Regex("""\d{4}-\d{2}""").matches(s) -> YearMonth.parse(s).let { Range(s, ms(it.atDay(1)), ms(it.plusMonths(1).atDay(1))) }
            else -> Range("${today.year} (this year)", ms(LocalDate.of(today.year, 1, 1)), tomorrow)
        }
    }

    private fun date(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate().toString()

    companion object {
        val periodParam = Param(
            "STRING",
            "this_year (default), last_year, this_month, last_month, last_30_days, last_90_days, last_12_months, " +
                "all_time, a year like 2025, or a month like 2026-03",
        )

        fun money(v: BigDecimal): String = v.setScale(2, RoundingMode.HALF_UP).toPlainString()
        private fun pct(v: BigDecimal, total: BigDecimal): String =
            if (total.signum() == 0) "0" else v.multiply(BigDecimal(100)).divide(total, 1, RoundingMode.HALF_UP).toPlainString()
        private fun num(v: Any?): BigDecimal? = when (v) {
            is Number -> BigDecimal(v.toString())
            is String -> v.replace(",", "").toBigDecimalOrNull()
            else -> null
        }
        private fun int(v: Any?, def: Int, max: Int): Int = ((v as? Number)?.toInt() ?: (v as? String)?.toIntOrNull() ?: def).coerceIn(1, max)
    }
}

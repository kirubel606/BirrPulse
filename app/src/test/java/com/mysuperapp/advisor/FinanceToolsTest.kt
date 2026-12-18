package com.mysuperapp.advisor

import com.mysuperapp.data.Goal
import com.mysuperapp.ledger.Entry
import com.mysuperapp.ledger.EntryStatus
import com.mysuperapp.parser.SmsParser
import com.mysuperapp.parser.RawSms
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneId

class FinanceToolsTest {
    private val zone = ZoneId.of("Africa/Addis_Ababa")
    private val today = LocalDate.of(2026, 12, 15)
    private fun at(d: LocalDate) = d.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

    private val named = SmsParser.parse(
        RawSms(
            1, "127",
            "Dear Customer, You have transferred ETB 1,000.00 to Abebe Kebede (2519****1234) on 10/12/2026 12:00:00. " +
                "Your transaction number is DLA1234567. The service fee is ETB 2.00. Your current E-Money Account balance is ETB 500.00.",
            at(LocalDate.of(2026, 12, 10)),
        )
    )

    private fun entry(id: String, d: LocalDate, change: String, sms: com.mysuperapp.parser.ParsedSms? = null) =
        Entry(id, "TELEBIRR", at(d), BigDecimal(change), BigDecimal.ZERO, null, EntryStatus.VERIFIED, sms)

    private val entries = listOf(
        entry("a", LocalDate.of(2026, 9, 5), "3000"),
        entry("b", LocalDate.of(2026, 10, 5), "-1000"),
        entry("c", LocalDate.of(2026, 11, 5), "-500"),
        entry("d", LocalDate.of(2026, 12, 10), "-1002", named),
        entry("e", LocalDate.of(2025, 6, 1), "9999"),
    )
    private val accounts = listOf(AccountSnapshot("TELEBIRR", "telebirr wallet", BigDecimal("500.00"), at(today)))
    private val goals = listOf(Goal(1, "New phone", BigDecimal("6000"), LocalDate.of(2027, 6, 1)))

    private fun tools(shareNames: Boolean, added: MutableList<Goal> = mutableListOf()) = FinanceTools(
        entries, emptySet(), accounts, goals, shareNames, today, zone,
        onAddGoal = { t, a, d, n -> Goal(2, t, a, d, n).also { added += it } },
    )

    @Test fun summaryOfThisYearExcludesOtherYears() {
        @Suppress("UNCHECKED_CAST")
        val s = tools(false).call("get_summary", mapOf("period" to "this_year")) as Map<String, Any?>
        assertEquals("3000.00", s["money_in"])
        assertEquals("2502.00", s["money_out"])
        assertEquals(4, s["transactions"])
    }

    @Test fun namesAreHiddenUnlessShared() {
        val hidden = tools(false).call("search_transactions", mapOf("period" to "this_month")).toString()
        assertFalse(hidden.contains("Abebe"))
        val shared = tools(true).call("search_transactions", mapOf("period" to "this_month")).toString()
        assertTrue(shared.contains("Abebe Kebede"))
        assertFalse(tools(false).contextSummary().contains("Abebe"))
    }

    @Test fun goalsShowMonthlyNeed() {
        val g = tools(false).call("get_goals", emptyMap()).toString()
        assertTrue(g, g.contains("needed_per_month=1000.00")) // 6000 over 6 months
    }

    @Test fun addGoalValidatesAndCreates() {
        val added = mutableListOf<Goal>()
        val t = tools(false, added)
        assertTrue(t.call("add_goal", mapOf("title" to "", "amount" to 5)).toString().contains("error"))
        t.call("add_goal", mapOf("title" to "Laptop", "amount" to 45000.0, "deadline" to "2027-03-01"))
        assertEquals("Laptop", added.single().title)
        assertEquals(LocalDate.of(2027, 3, 1), added.single().deadline)
    }

    @Test fun toolResultsEncodeAsJson() {
        val json = AdvisorAgent.toJson(tools(false).call("get_spending_categories", mapOf("period" to "all_time")))
        assertTrue(json.toString().contains("\"total_out\":\"2502.00\""))
    }

    @Test fun ranksGeminiModels() {
        val ranked = rankGemini(listOf("gemini-2.5-flash", "gemini-3.8-flash", "gemini-3.1-pro-preview", "gemini-3.5-flash-lite",
            "gemini-3.7-flash", "gemini-flash-latest", "gemini-3.8-flash-tts"))
        assertEquals(listOf("gemini-3.8-flash", "gemini-3.7-flash", "gemini-2.5-flash", "gemini-3.5-flash-lite", "gemini-flash-latest"), ranked)
    }

    @Test fun ranksGroqModelsAndSkipsSpeech() {
        val ranked = rankGroq(listOf("whisper-large-v3", "llama-3.3-70b-versatile", "openai/gpt-oss-120b", "meta-llama/llama-guard-4-12b"))
        assertEquals(listOf("openai/gpt-oss-120b", "llama-3.3-70b-versatile"), ranked)
    }

    @Test fun overloadAndQuotaErrorsFallBack() {
        assertTrue(LlmException("x", 503).retryable)
        assertTrue(LlmException("x", 429).retryable)
        assertFalse(LlmException("That API key isn't valid", 400).retryable)
        assertTrue(LlmException("bad", 401).badKey)
    }
}

package com.mysuperapp.advisor

import com.mysuperapp.data.Goal
import com.mysuperapp.ledger.Entry
import com.mysuperapp.ledger.EntryStatus
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneId

/**
 * Live check against the real AI APIs with sample data (no personal data). Skipped unless
 * BP_GEMINI_KEY and/or BP_GROQ_KEY are set in the environment.
 */
class LiveAdvisorCheck {
    private val zone = ZoneId.of("Africa/Addis_Ababa")
    private fun e(id: String, d: LocalDate, v: String) =
        Entry(id, "TELEBIRR", d.atTime(10, 0).atZone(zone).toInstant().toEpochMilli(), BigDecimal(v), BigDecimal.ZERO, null, EntryStatus.VERIFIED, null)

    private val tools = FinanceTools(
        listOf(e("1", LocalDate.of(2026, 10, 3), "8000"), e("2", LocalDate.of(2026, 11, 2), "-2500"), e("3", LocalDate.of(2026, 12, 1), "-1200")),
        emptySet(),
        listOf(AccountSnapshot("TELEBIRR", "telebirr wallet", BigDecimal("4300"), null)),
        listOf(Goal(1, "New phone", BigDecimal("20000"), LocalDate.of(2027, 6, 1))),
        shareNames = false, today = LocalDate.of(2026, 12, 16), zone = zone,
    )

    private fun run(backend: LlmBackend, lang: AdvisorLanguage) {
        val ranked = backend.rank(backend.listModels())
        println("${backend.label} models (ranked): ${ranked.take(6)}")
        val agent = AdvisorAgent()
        val reply = agent.ask(ranked.take(3).map { backend to it }, lang.suggestions[2],
            AdvisorPrompt.system(lang, tools.contextSummary()), tools) { println("  step: $it") }
        println("${backend.label} via ${reply.via}:\n${reply.text.take(600)}\n")
    }

    @Test fun gemini() {
        val key = System.getenv("BP_GEMINI_KEY"); assumeTrue(key != null)
        run(GeminiBackend(key!!, ""), AdvisorLanguage.AMHARIC)
    }

    @Test fun groq() {
        val key = System.getenv("BP_GROQ_KEY"); assumeTrue(key != null)
        run(GroqBackend(key!!, ""), AdvisorLanguage.ENGLISH)
    }
}

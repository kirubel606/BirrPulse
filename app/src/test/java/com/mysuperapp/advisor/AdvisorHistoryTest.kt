package com.mysuperapp.advisor

import com.mysuperapp.data.ChatExchange
import org.junit.Assert.assertEquals
import org.junit.Test

class AdvisorHistoryTest {
    private val tools = FinanceTools(emptyList(), emptySet(), emptyList(), emptyList(), shareNames = false)

    @Test fun restoredRepliesReachTheModelAndNewChatsStartEmpty() {
        val history = listOf(
            ChatExchange(1, "What's my balance?", "**800 ETB**", via = "Gemini"),
            ChatExchange(2, "What was it yesterday?", "Provider timed out", error = true),
            ChatExchange(3, "What's my usual balance?"),
        ).mapNotNull(ChatExchange::completedTurn)
        val received = mutableListOf<List<Turn>>()
        val backend = object : LlmBackend {
            override val provider = "test"
            override val label = "Test"
            override var model = "test"
            override fun listModels() = listOf(model)
            override fun rank(models: List<String>) = models
            override fun run(
                system: String, history: List<Turn>, user: String, tools: FinanceTools, onStep: (String) -> Unit,
            ): String {
                received.add(history)
                return "A short reply"
            }
        }
        val attempts = listOf(backend to backend.model)
        val agent = AdvisorAgent()

        agent.ask(attempts, "Can I save half?", "system", tools, history) {}
        agent.ask(attempts, "How much did I spend?", "system", tools) {}

        assertEquals(listOf(listOf(Turn("What's my balance?", "**800 ETB**")), emptyList()), received)
    }
}

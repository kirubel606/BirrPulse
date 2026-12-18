package com.mysuperapp.advisor

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/** An AI provider error. [retryable] = worth trying again / with another model or provider. */
class LlmException(message: String, val status: Int = 0) : Exception(message) {
    val badKey: Boolean get() = status == 401 || status == 403 ||
        (status == 400 && message.orEmpty().contains("API key", ignoreCase = true))
    val retryable: Boolean get() = status == 0 || status == 404 || status == 408 || status == 429 || status >= 500 ||
        (status == 400 && message.orEmpty().contains("tool", ignoreCase = true))
}

/** One finished exchange, kept provider-neutral so a conversation can continue on another model. */
data class Turn(val user: String, val assistant: String)

/** A chat model provider with function calling. */
interface LlmBackend {
    val provider: String          // "gemini" | "groq"
    val label: String             // "Gemini" | "Groq"
    var model: String
    fun listModels(): List<String>
    /** Usable chat models, best first. */
    fun rank(models: List<String>): List<String>
    /** One user question: runs the tool loop and returns the final text. */
    fun run(system: String, history: List<Turn>, user: String, tools: FinanceTools, onStep: (String) -> Unit): String
}

private fun firstLine(s: String?) = s?.lineSequence()?.firstOrNull()?.trim()?.take(220)

internal object Http {
    fun call(method: String, url: String, headers: Map<String, String>, body: String?, providerLabel: String): JSONObject {
        var attempt = 0
        while (true) {
            attempt++
            try {
                return once(method, url, headers, body, providerLabel)
            } catch (e: LlmException) {
                // Brief overloads (5xx) and dropped connections: wait a little and try once more.
                if (attempt < 2 && (e.status == 0 || e.status in 500..599)) {
                    Thread.sleep(1500L)
                    continue
                }
                throw e
            }
        }
    }

    private fun once(method: String, url: String, headers: Map<String, String>, body: String?, label: String): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 20_000
            c.readTimeout = 45_000
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            if (body != null) {
                c.doOutput = true
                c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val msg = runCatching { JSONObject(text).getJSONObject("error").getString("message") }.getOrNull()
                throw LlmException(describe(label, code, msg), code)
            }
            return JSONObject(text)
        } catch (e: SocketTimeoutException) {
            throw LlmException("$label took too long to answer.", 408)
        } catch (e: IOException) {
            throw LlmException("Couldn't reach $label. Check your internet connection.")
        } finally {
            c.disconnect()
        }
    }

    private fun describe(label: String, code: Int, msg: String?): String {
        val detail = firstLine(msg)
        return when {
            code == 400 && msg?.contains("API key", true) == true -> "That $label API key isn't valid. Check it in Settings."
            code == 401 -> "That $label API key isn't valid. Check it in Settings."
            code == 403 -> "This $label key isn't allowed to do that ($detail)."
            code == 429 -> "$label free-tier limit reached ($detail)"
            code == 404 -> "$label model not available ($detail)"
            code >= 500 -> "$label is overloaded right now ($code${detail?.let { ": $it" } ?: ""})"
            else -> "$label error $code${detail?.let { ": $it" } ?: ""}"
        }
    }
}

private fun stepLabel(tool: String) = when (tool) {
    "get_summary" -> "Reading your cash flow…"
    "get_spending_categories" -> "Checking spending categories…"
    "get_top_counterparties" -> "Looking at who you pay and who pays you…"
    "search_transactions" -> "Searching your transactions…"
    "get_goals" -> "Reading your goals…"
    "add_goal" -> "Adding a goal…"
    else -> "Thinking…"
}

private fun runTool(tools: FinanceTools, name: String, args: Map<String, Any?>): Any =
    runCatching { tools.call(name, args) }.getOrElse { mapOf("error" to (it.message ?: "failed")) }

private const val MAX_ROUNDS = 5
private const val GAVE_UP = "I looked at a lot of data but couldn't finish. Please ask a more specific question."

// ==================================================================== Gemini

/** Google Gemini (generativelanguage.googleapis.com) with the user's own key. */
class GeminiBackend(private val apiKey: String, override var model: String) : LlmBackend {
    override val provider = "gemini"
    override val label = "Gemini"
    private val base = "https://generativelanguage.googleapis.com/v1beta"
    private val headers get() = mapOf("x-goog-api-key" to apiKey)

    override fun listModels(): List<String> {
        val out = ArrayList<String>()
        var page: String? = null
        do {
            val res = Http.call("GET", "$base/models?pageSize=200" + (page?.let { "&pageToken=$it" } ?: ""), headers, null, label)
            val arr = res.optJSONArray("models") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val m = arr.getJSONObject(i)
                val methods = m.optJSONArray("supportedGenerationMethods") ?: JSONArray()
                if ((0 until methods.length()).any { methods.optString(it) == "generateContent" }) out += m.optString("name").removePrefix("models/")
            }
            page = res.optString("nextPageToken").ifEmpty { null }
        } while (page != null)
        return out
    }

    override fun rank(models: List<String>): List<String> = rankGemini(models)

    override fun run(system: String, history: List<Turn>, user: String, tools: FinanceTools, onStep: (String) -> Unit): String {
        val contents = ArrayList<JSONObject>()
        history.forEach { t ->
            contents += textContent("user", t.user)
            contents += textContent("model", t.assistant)
        }
        contents += textContent("user", user)
        val toolJson = JSONArray().put(JSONObject().put("functionDeclarations", declarations(tools.declarations, upper = true)))
        repeat(MAX_ROUNDS) {
            val body = JSONObject()
                .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
                .put("contents", JSONArray(contents))
                .put("tools", toolJson)
            val res = Http.call("POST", "$base/models/$model:generateContent", headers, body.toString(), label)
            val cand = res.optJSONArray("candidates")?.optJSONObject(0)
                ?: throw LlmException(res.optJSONObject("promptFeedback")?.optString("blockReason")
                    ?.let { "Gemini declined to answer ($it)." } ?: "Gemini returned no answer.", 500)
            val content = cand.optJSONObject("content")
                ?: throw LlmException("Gemini stopped without an answer (${cand.optString("finishReason", "unknown")}).", 500)
            if (!content.has("role")) content.put("role", "model")
            contents += content // verbatim, including thought signatures required for the tool loop

            val parts = content.optJSONArray("parts") ?: JSONArray()
            val calls = (0 until parts.length()).mapNotNull { parts.getJSONObject(it).optJSONObject("functionCall") }
            if (calls.isEmpty()) {
                return (0 until parts.length()).map { parts.getJSONObject(it) }
                    .filter { !it.optBoolean("thought") }
                    .joinToString("") { it.optString("text") }.trim().ifEmpty { "…" }
            }
            val responses = JSONArray()
            for (call in calls) {
                val name = call.optString("name")
                onStep(stepLabel(name))
                val result = runTool(tools, name, call.optJSONObject("args")?.let(::toMap) ?: emptyMap())
                responses.put(JSONObject().put("functionResponse",
                    JSONObject().put("name", name).put("response", JSONObject().put("result", toJson(result)))))
            }
            contents += JSONObject().put("role", "user").put("parts", responses)
        }
        return GAVE_UP
    }

    private fun textContent(role: String, text: String) =
        JSONObject().put("role", role).put("parts", JSONArray().put(JSONObject().put("text", text)))
}

/** Gemini chat models, best first: newest "flash", then newer "flash-lite", then the -latest aliases. */
fun rankGemini(models: List<String>): List<String> {
    val re = Regex("""^gemini-(\d+(?:\.\d+)?)-flash(-lite)?$""")
    val versioned = models.mapNotNull { m -> re.find(m)?.let { Triple(m, it.groupValues[1].toDouble(), it.groupValues[2].isNotEmpty()) } }
    val flash = versioned.filter { !it.third }.sortedByDescending { it.second }.map { it.first }
    val lite = versioned.filter { it.third }.sortedByDescending { it.second }.map { it.first }
    val aliases = listOf("gemini-flash-latest", "gemini-flash-lite-latest").filter { it in models }
    return (flash + lite + aliases).distinct()
}

// ==================================================================== Groq

/** Groq (OpenAI-compatible API at api.groq.com) with the user's own key. */
class GroqBackend(private val apiKey: String, override var model: String) : LlmBackend {
    override val provider = "groq"
    override val label = "Groq"
    private val base = "https://api.groq.com/openai/v1"
    private val headers get() = mapOf("Authorization" to "Bearer $apiKey")

    override fun listModels(): List<String> {
        val arr = Http.call("GET", "$base/models", headers, null, label).optJSONArray("data") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .filter { it.optBoolean("active", true) }
            .map { it.optString("id") }
    }

    override fun rank(models: List<String>): List<String> = rankGroq(models)

    override fun run(system: String, history: List<Turn>, user: String, tools: FinanceTools, onStep: (String) -> Unit): String {
        val messages = ArrayList<JSONObject>()
        messages += JSONObject().put("role", "system").put("content", system)
        history.forEach { t ->
            messages += JSONObject().put("role", "user").put("content", t.user)
            messages += JSONObject().put("role", "assistant").put("content", t.assistant)
        }
        messages += JSONObject().put("role", "user").put("content", user)
        val toolJson = JSONArray().apply {
            declarations(tools.declarations, upper = false).let { arr ->
                for (i in 0 until arr.length()) put(JSONObject().put("type", "function").put("function", arr.getJSONObject(i)))
            }
        }
        repeat(MAX_ROUNDS) {
            val body = JSONObject().put("model", model).put("messages", JSONArray(messages))
                .put("tools", toolJson).put("tool_choice", "auto").put("temperature", 0.5)
            val res = Http.call("POST", "$base/chat/completions", headers, body.toString(), label)
            val msg = res.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")
                ?: throw LlmException("Groq returned no answer.", 500)
            val calls = msg.optJSONArray("tool_calls")
            // Keep only what the API accepts back.
            val assistant = JSONObject().put("role", "assistant").put("content", if (msg.isNull("content")) "" else msg.optString("content"))
            if (calls != null && calls.length() > 0) assistant.put("tool_calls", calls)
            messages += assistant
            if (calls == null || calls.length() == 0) return msg.optString("content").trim().ifEmpty { "…" }
            for (i in 0 until calls.length()) {
                val call = calls.getJSONObject(i)
                val fn = call.getJSONObject("function")
                val name = fn.optString("name")
                onStep(stepLabel(name))
                val args = runCatching { toMap(JSONObject(fn.optString("arguments").ifBlank { "{}" })) }.getOrDefault(emptyMap())
                messages += JSONObject().put("role", "tool").put("tool_call_id", call.optString("id"))
                    .put("content", toJson(runTool(tools, name, args)).toString())
            }
        }
        return GAVE_UP
    }
}

/** Groq models good at tool use, best first; speech/guard models are left out. */
fun rankGroq(models: List<String>): List<String> {
    val skip = Regex("whisper|guard|tts|playai|orpheus|prompt|distil|embed|compound", RegexOption.IGNORE_CASE)
    val prefs = listOf("gpt-oss-120b", "kimi-k2", "llama-4-maverick", "qwen3", "llama-3.3-70b", "gpt-oss-20b", "llama-4-scout")
    val usable = models.filter { !skip.containsMatchIn(it) }
    val ranked = prefs.flatMap { p -> usable.filter { it.contains(p, ignoreCase = true) } }
    return (ranked + usable).distinct()
}

// ==================================================================== agent

/**
 * The adviser conversation. Tries the preferred model; if it is overloaded, rate-limited or retired,
 * moves on to the next model, then to the other provider (when that key is set).
 */
class AdvisorAgent {
    data class Reply(val text: String, val via: String)

    /** [attempts] = (backend, model) pairs in the order to try. */
    fun ask(
        attempts: List<Pair<LlmBackend, String>>,
        user: String,
        system: String,
        tools: FinanceTools,
        history: List<Turn> = emptyList(),
        onStep: (String) -> Unit,
    ): Reply {
        require(attempts.isNotEmpty())
        var last: LlmException? = null
        for ((backend, model) in attempts) {
            backend.model = model
            try {
                if (last != null) onStep("Trying ${backend.label} · $model…")
                val text = backend.run(system, history.takeLast(8), user, tools, onStep)
                return Reply(text, "${backend.label} · $model")
            } catch (e: LlmException) {
                last = e
                if (!e.retryable) throw e
            }
        }
        throw last!!
    }

    companion object {
        fun toJson(v: Any?): Any = advisorJson(v)
    }
}

internal fun declarations(list: List<ToolDecl>, upper: Boolean) = JSONArray().apply {
    fun t(type: String) = if (upper) type.uppercase() else type.lowercase()
    list.forEach { d ->
        val props = JSONObject()
        d.params.forEach { (k, p) ->
            props.put(k, JSONObject().put("type", t(p.type)).put("description", p.description).apply {
                p.enum?.let { put("enum", JSONArray(it)) }
            })
        }
        val params = JSONObject().put("type", t("object")).put("properties", props)
        if (d.required.isNotEmpty()) params.put("required", JSONArray(d.required))
        val decl = JSONObject().put("name", d.name).put("description", d.description)
        // Gemini rejects empty OBJECT schemas; OpenAI-style APIs want a schema always.
        if (d.params.isNotEmpty() || !upper) decl.put("parameters", params)
        put(decl)
    }
}

fun advisorJson(v: Any?): Any = toJson(v)

private fun toJson(v: Any?): Any = when (v) {
    null -> JSONObject.NULL
    is Map<*, *> -> JSONObject().apply { v.forEach { (k, x) -> put(k.toString(), toJson(x)) } }
    is List<*> -> JSONArray().apply { v.forEach { put(toJson(it)) } }
    is Number, is Boolean, is String -> v
    else -> v.toString()
}

private fun toMap(o: JSONObject): Map<String, Any?> = o.keys().asSequence().associateWith { k ->
    when (val x = o.get(k)) {
        JSONObject.NULL -> null
        is JSONObject -> toMap(x)
        is JSONArray -> (0 until x.length()).map { x.get(it) }
        else -> x
    }
}

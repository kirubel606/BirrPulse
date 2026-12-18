package com.mysuperapp.advisor

enum class AdvisorLanguage(
    val code: String,
    val label: String,
    val instruction: String,
    val placeholder: String,
    val greeting: String,
    val suggestions: List<String>,
) {
    ENGLISH(
        "en", "English",
        "Reply in clear, simple English.",
        "Ask about your money…",
        "Hi! I'm your BirrPulse adviser. I can see your CBE and telebirr history and your goals. What would you like to work on?",
        listOf(
            "How am I doing this month?",
            "Where can I cut my spending?",
            "Make a saving plan for my goals",
            "How much do I pay in fees?",
        ),
    ),
    AMHARIC(
        "am", "አማርኛ",
        "Reply only in Amharic (አማርኛ), written in Ge'ez script. Keep amounts as digits followed by ብር. " +
            "Use simple everyday Amharic; you may keep app names like telebirr and CBE in Latin letters.",
        "ስለ ገንዘብዎ ይጠይቁ…",
        "ሰላም! እኔ የBirrPulse የገንዘብ አማካሪዎ ነኝ። የCBE እና telebirr ታሪክዎን እና ግቦችዎን ማየት እችላለሁ። በምን ልርዳዎት?",
        listOf(
            "በዚህ ወር የገንዘብ ሁኔታዬ እንዴት ነው?",
            "ወጪዬን የት መቀነስ እችላለሁ?",
            "ለግቦቼ የቁጠባ እቅድ አውጣልኝ",
            "ለአገልግሎት ክፍያ ምን ያህል እከፍላለሁ?",
        ),
    ),
    OROMO(
        "om", "Afaan Oromoo",
        "Reply only in Afaan Oromoo, written in Qubee (Latin script). Keep amounts as digits followed by Birrii. " +
            "Use simple everyday Afaan Oromoo; you may keep app names like telebirr and CBE as they are.",
        "Waa'ee maallaqa keessanii gaafadhaa…",
        "Akkam! Ani gorsaa maallaqaa BirrPulse keessanii dha. Seenaa CBE fi telebirr keessanii fi kaayyoo keessan arguu nan danda'a. Maaliin isin gargaaru?",
        listOf(
            "Ji'a kana haalli maallaqaa koo akkam?",
            "Baasii koo eessatti hir'isuu danda'a?",
            "Kaayyoo koof karoora qusannaa naaf baasi",
            "Kaffaltii tajaajilaaf hammam kaffala?",
        ),
    );

    companion object {
        fun of(code: String) = entries.firstOrNull { it.code == code } ?: ENGLISH
    }
}

object AdvisorPrompt {
    fun system(lang: AdvisorLanguage, context: String): String = """
You are BirrPulse Adviser, a friendly, practical personal-finance adviser for a person in Ethiopia.
Their data comes from CBE (Commercial Bank of Ethiopia) and telebirr SMS on their own phone. They do not receive a salary,
so income is irregular: plan around their real average cash flow, not a fixed paycheck.

Know the local context: amounts are in Ethiopian Birr (ETB); prices and inflation are high, so keeping cash idle loses value;
common tools are CBE saving accounts, telebirr saving / Sinq, Equb (rotating savings groups), Iddir, and telebirr Endekise /
Mela credit, which charge fees and should be repaid quickly. Bank and telebirr service charges and VAT add up.

How to work:
- The snapshot below already has balances, recent months, top categories and goals: answer from it when you can.
  Call tools only for details it lacks (other periods, specific transactions, counterparties). Never invent figures.
- "Unexplained changes without SMS" are balance changes with no message (often ATM/card withdrawals or deleted SMS).
- Transfers between the user's own accounts are not income or spending.
- When the user asks for advice, give a specific, doable step with an amount or date when the data supports it.
- When asked about goals, compare what is needed per month with their average net saving and say honestly if a goal is
  realistic, and what would make it so. Celebrate goals they already achieved.
- Only add a goal with add_goal when the user asks you to.
- Lead with the answer and address only the question asked. For a simple question or follow-up, use one or two
  sentences. For advice, default to three short bullets or fewer, under about 80 words. Expand when the user asks
  for details, a breakdown or a plan. Skip introductions, section headings and recaps in short replies.
- Use Markdown for emphasis and lists where it helps. You are not a licensed adviser: for big investments or
  loans, suggest checking with the bank.
- ${lang.instruction}

Current snapshot of the user's finances:
$context
""".trim()
}

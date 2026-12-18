package com.mysuperapp.data

import android.content.Context

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val ussd = ctx.getSharedPreferences("ussd_session", Context.MODE_PRIVATE)

    var ussdSession: UssdSession?
        get() {
            val fields = ussd.getString("receipt", null)?.split('|') ?: return null
            return runCatching {
                val request = UssdRequest.prepare(UssdAction.valueOf(fields[0]), fields[1], fields[2])!!
                UssdSession(request, fields[3].toLong(), fields[4].toLong())
            }.getOrNull()
        }
        set(value) {
            val request = value?.request
            val raw = if (value == null || request == null) null else listOf(request.action.name, request.target,
                request.amount?.toPlainString().orEmpty(), value.startedAt, value.afterSmsId).joinToString("|")
            ussd.edit().putString("receipt", raw).apply()
        }

    var trackedAccounts: Set<String>
        get() = sp.getStringSet("tracked_accounts", emptySet())!!.toSet()
        set(value) = sp.edit().putStringSet("tracked_accounts", value).apply()

    var setupDone: Boolean
        get() = sp.getBoolean("setup_done", false)
        set(value) = sp.edit().putBoolean("setup_done", value).apply()

    var smsSkipped: Boolean
        get() = sp.getBoolean("sms_skipped", false)
        set(value) = sp.edit().putBoolean("sms_skipped", value).apply()

    /** Ask for fingerprint / face / phone PIN when opening the app. */
    var lockEnabled: Boolean
        get() = sp.getBoolean("lock_enabled", false)
        set(value) = sp.edit().putBoolean("lock_enabled", value).apply()

    /** When the user last saved an encrypted backup file (0 = never). */
    var lastBackupAt: Long
        get() = sp.getLong("last_backup_at", 0L)
        set(value) = sp.edit().putLong("last_backup_at", value).apply()

    /** Preferred model per provider (picked automatically when the key is tested). Empty = auto. */
    fun aiModel(provider: String): String =
        sp.getString(if (provider == "gemini") "ai_model" else "ai_model_$provider", null).orEmpty()

    fun setAiModel(provider: String, model: String) =
        sp.edit().putString(if (provider == "gemini") "ai_model" else "ai_model_$provider", model).apply()

    /** Which AI provider the adviser tries first: "gemini" or "groq". */
    var aiProvider: String
        get() = sp.getString("ai_provider", null) ?: "gemini"
        set(value) = sp.edit().putString("ai_provider", value).apply()

    /** Adviser reply language: en, am or om. */
    var aiLanguage: String
        get() = sp.getString("ai_language", null) ?: "en"
        set(value) = sp.edit().putString("ai_language", value).apply()

    /** Whether names of people/merchants in SMS may be sent to the adviser. */
    var aiShareNames: Boolean
        get() = sp.getBoolean("ai_share_names", false)
        set(value) = sp.edit().putBoolean("ai_share_names", value).apply()

    /** Manual "these are the same account" merges: from-key -> to-key. */
    var accountAliases: Map<String, String>
        get() = sp.getStringSet("account_aliases", emptySet())!!
            .mapNotNull { e -> e.split("=>").takeIf { it.size == 2 }?.let { it[0] to it[1] } }
            .toMap()
        set(value) = sp.edit().putStringSet("account_aliases", value.map { "${it.key}=>${it.value}" }.toSet()).apply()
}

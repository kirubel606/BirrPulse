package com.mysuperapp.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AI provider API keys (Gemini, Groq), encrypted with a key that lives in the phone's Android Keystore
 * (hardware-backed where available). Stored in "secrets.xml", which the backup rules leave out, so keys
 * never go to the cloud.
 */
class Secrets(ctx: Context) {
    private val sp = ctx.getSharedPreferences("secrets", Context.MODE_PRIVATE)

    /** Provider ids: "gemini", "groq". */
    fun apiKey(provider: String): String? = sp.getString(keyName(provider), null)?.let { decrypt(it) }

    fun setApiKey(provider: String, value: String?) {
        if (value.isNullOrBlank()) sp.edit().remove(keyName(provider)).remove(hintName(provider)).apply()
        else sp.edit().putString(keyName(provider), encrypt(value.trim())).putString(hintName(provider), value.trim().takeLast(4)).apply()
    }

    /** Last 4 characters of a key that is saved and readable, to show which key it is. */
    fun hint(provider: String): String? = sp.getString(hintName(provider), null)?.takeIf { apiKey(provider) != null }

    // Gemini keeps its original pref names so keys saved by v0.3 still work.
    private fun keyName(p: String) = if (p == "gemini") "gemini_key" else "${p}_key"
    private fun hintName(p: String) = if (p == "gemini") "gemini_hint" else "${p}_hint"

    private fun masterKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, masterKey())
        return Base64.encodeToString(c.iv + c.doFinal(plain.toByteArray()), Base64.NO_WRAP)
    }

    /** Null if it can't be read (e.g. data restored onto another phone). */
    private fun decrypt(stored: String): String? = runCatching {
        val b = Base64.decode(stored, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, masterKey(), GCMParameterSpec(128, b, 0, 12))
        String(c.doFinal(b, 12, b.size - 12))
    }.getOrNull()

    private companion object {
        const val ALIAS = "birrpulse_api_key"
    }
}

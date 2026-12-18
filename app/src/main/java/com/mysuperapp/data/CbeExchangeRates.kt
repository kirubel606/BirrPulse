package com.mysuperapp.data

import android.content.Context
import android.net.http.X509TrustManagerExtensions
import com.mysuperapp.R
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.math.BigDecimal
import java.net.URL
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

internal data class CbeRate(
    val currency: String,
    val cashBuy: BigDecimal?,
    val cashSell: BigDecimal?,
    val transferBuy: BigDecimal?,
    val transferSell: BigDecimal?,
)

internal data class CbeRateSheet(val date: LocalDate, val rates: List<CbeRate>)

private const val CBE_HOST = "combanketh.et"

internal class CbeExchangeRates(context: Context) {
    private val cache = context.getSharedPreferences("cbe_exchange_rates", Context.MODE_PRIVATE)
    private val tls by lazy { cbeTls(context) }

    fun cached(): CbeRateSheet? = cache.getString("latest_response", null)?.let {
        runCatching { parseCbeRates(it) }.getOrNull()
    }

    fun refresh(): CbeRateSheet {
        val today = LocalDate.now(ZoneId.of("Africa/Addis_Ababa"))
        val latest = loadCbeRates(today, ::get)
        val previous = cached()
        if (previous != null && previous.date > latest.date) throw IOException("CBE returned an older publication")
        cache.edit().putString("latest_response", latest.toCacheJson()).apply()
        return latest
    }

    private fun get(query: String): String {
        val url = URL("https://$CBE_HOST/cbeapi/daily-exchange-rates/?$query")
        val connection = url.openConnection() as HttpsURLConnection
        return try {
            connection.sslSocketFactory = tls.socketFactory
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 8_000
            connection.readTimeout = 8_000
            connection.setRequestProperty("Accept", "application/json")
            val status = connection.responseCode
            if (status == 404 && query.contains("&Date=")) return "[]"
            if (status !in 200..299) throw IOException("CBE exchange rates HTTP $status")
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}

private fun cbeTls(context: Context): SSLContext {
    // CBE currently serves the leaf alone. Supply its issuer as chain material, then let
    // Android validate the resulting path against its normal trust store and host policy.
    val intermediate = context.resources.openRawResource(R.raw.digicert_ev_rsa_ca_g2).use {
        CertificateFactory.getInstance("X.509").generateCertificate(it) as X509Certificate
    }
    val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
    factory.init(null as KeyStore?)
    val system = factory.trustManagers.filterIsInstance<X509TrustManager>().single()
    val hostTrust = X509TrustManagerExtensions(system)
    val cbeTrust = object : X509TrustManager by system {
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            val completed = if (chain.size == 1 && chain[0].issuerX500Principal == intermediate.subjectX500Principal) {
                chain + intermediate
            } else chain
            hostTrust.checkServerTrusted(completed, authType, CBE_HOST)
        }
    }
    return SSLContext.getInstance("TLS").apply { init(null, arrayOf(cbeTrust), null) }
}

internal fun loadCbeRates(today: LocalDate, get: (String) -> String): CbeRateSheet {
    val publication = parseCbeRates(get("_limit=1&Date=$today"))
    if (publication?.date == today) return publication
    return parseCbeRates(get("_sort=Date%3Adesc&_limit=1"))?.takeIf { it.date <= today }
        ?: throw IOException("CBE did not return a published rate sheet")
}

private fun CbeRateSheet.toCacheJson(): String =
    JSONObject().put("Date", date.toString()).put("ExchangeRate", JSONArray().apply {
        rates.forEach { rate ->
            put(JSONObject()
                .put("currency", JSONObject().put("CurrencyCode", rate.currency))
                .put("cashBuying", rate.cashBuy?.toPlainString())
                .put("cashSelling", rate.cashSell?.toPlainString())
                .put("transactionalBuying", rate.transferBuy?.toPlainString())
                .put("transactionalSelling", rate.transferSell?.toPlainString()))
        }
    }).toString()

internal fun parseCbeRates(body: String): CbeRateSheet? {
    val records = when (val json = JSONTokener(body).nextValue()) {
        is JSONArray -> (0 until json.length()).mapNotNull(json::optJSONObject)
        is JSONObject -> listOf(json)
        else -> return null
    }
    return records.mapNotNull { record ->
        val published = record.optString("Date", record.optString("date"))
        val date = runCatching { LocalDate.parse(published) }.getOrNull() ?: return@mapNotNull null
        val rates = record.optJSONArray("ExchangeRate") ?: record.optJSONArray("exchangeRate") ?: return@mapNotNull null
        val rows = (0 until rates.length()).mapNotNull row@{ index ->
            val row = rates.optJSONObject(index) ?: return@row null
            val code = row.optJSONObject("currency")?.optString("CurrencyCode").orEmpty().trim().uppercase(Locale.ROOT)
            if (!code.matches(Regex("[A-Z]{3}"))) return@row null
            CbeRate(code, row.amount("cashBuying"), row.amount("cashSelling"),
                row.amount("transactionalBuying"), row.amount("transactionalSelling")).takeIf {
                it.cashBuy != null || it.cashSell != null || it.transferBuy != null || it.transferSell != null
            }
        }.distinctBy(CbeRate::currency)
        rows.takeIf { it.isNotEmpty() }?.let { CbeRateSheet(date, it) }
    }.maxByOrNull(CbeRateSheet::date)
}

private fun JSONObject.amount(field: String): BigDecimal? =
    optString(field).toBigDecimalOrNull()?.takeIf { it.signum() > 0 }

package com.mysuperapp.ui

import java.math.BigDecimal
import java.text.DecimalFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object Fmt {
    private val number = DecimalFormat("#,##0.00")
    private val whole = DecimalFormat("#,##0")
    private val dateTime = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm")
    private val shortDateTime = DateTimeFormatter.ofPattern("d MMM, HH:mm")
    private val date = DateTimeFormatter.ofPattern("d MMM yyyy")
    private val month = DateTimeFormatter.ofPattern("MMM yyyy")
    private val monthShort = DateTimeFormatter.ofPattern("MMM")

    const val HIDDEN = "••••••"

    fun etb(v: BigDecimal): String = "ETB " + number.format(v)
    fun signed(v: BigDecimal): String = (if (v.signum() >= 0) "+" else "−") + number.format(v.abs())
    fun plain(v: BigDecimal): String = number.format(v)

    /** Compact amount for charts and tiles: 12.4K, 1.2M. */
    fun compact(v: BigDecimal): String {
        val d = v.abs().toDouble()
        val sign = if (v.signum() < 0) "−" else ""
        return sign + when {
            d >= 1_000_000 -> String.format("%.1fM", d / 1_000_000)
            d >= 10_000 -> String.format("%.0fK", d / 1_000)
            d >= 1_000 -> String.format("%.1fK", d / 1_000)
            else -> whole.format(d)
        }
    }

    // Privacy-aware variants (eye toggle in the header).
    fun etb(v: BigDecimal?, hide: Boolean): String = when {
        v == null -> "—"
        hide -> "ETB $HIDDEN"
        else -> etb(v)
    }
    fun plain(v: BigDecimal, hide: Boolean): String = if (hide) HIDDEN else plain(v)
    fun signed(v: BigDecimal, hide: Boolean): String = if (hide) (if (v.signum() >= 0) "+" else "−") + HIDDEN else signed(v)
    fun compact(v: BigDecimal, hide: Boolean): String = if (hide) "•••" else compact(v)

    private fun zoned(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    fun dateTime(ms: Long): String = zoned(ms).format(dateTime)
    fun shortDateTime(ms: Long): String = zoned(ms).format(shortDateTime)
    fun date(ms: Long): String = zoned(ms).format(date)
    fun month(ms: Long): String = zoned(ms).format(month)
    fun month(ym: java.time.YearMonth): String = ym.format(month)
    fun monthShort(ym: java.time.YearMonth): String = ym.format(monthShort)

    /** "just now", "12m ago", "3h ago", "2d ago", or the date. */
    fun ago(ms: Long?, now: Long = System.currentTimeMillis()): String {
        if (ms == null) return "never"
        val min = (now - ms) / 60_000
        return when {
            min < 1 -> "just now"
            min < 60 -> "${min}m ago"
            min < 24 * 60 -> "${min / 60}h ago"
            min < 7 * 24 * 60 -> "${min / (24 * 60)}d ago"
            else -> date(ms)
        }
    }
}

object Palette {
    val moneyIn = Brand.emerald600
    val moneyOut = Brand.rose600
    val warning = Brand.amber600
    val info = Brand.sky600
}

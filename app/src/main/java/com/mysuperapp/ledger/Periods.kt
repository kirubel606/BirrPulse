package com.mysuperapp.ledger

import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

sealed interface Period {
    fun contains(time: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean
    val label: String

    data class Year(val year: Int) : Period {
        override fun contains(time: Long, zone: ZoneId) = Instant.ofEpochMilli(time).atZone(zone).year == year
        override val label: String
            get() = if (year == currentYear()) "This year ($year)" else year.toString()
    }

    data object AllTime : Period {
        override fun contains(time: Long, zone: ZoneId) = true
        override val label = "All time"
    }

    companion object {
        fun currentYear(): Int = LocalDate.now().year
        /** The app always opens on the current year; all-time is only shown when chosen. */
        fun default(): Period = Year(currentYear())
    }
}

data class Totals(
    val moneyIn: BigDecimal,
    val moneyOut: BigDecimal,
    val fees: BigDecimal,
    /** Absolute sum of balance changes no SMS explained (already included in in/out). */
    val unexplained: BigDecimal,
    val gapCount: Int,
    /** Money moved between the user's own tracked accounts (not counted as in/out). */
    val movedBetweenOwn: BigDecimal,
    val count: Int,
) {
    val net: BigDecimal get() = moneyIn - moneyOut

    companion object {
        fun of(entries: List<Entry>, internal: Set<String> = emptySet()): Totals {
            var moneyIn = BigDecimal.ZERO
            var moneyOut = BigDecimal.ZERO
            var fees = BigDecimal.ZERO
            var unexplained = BigDecimal.ZERO
            var moved = BigDecimal.ZERO
            var gaps = 0
            for (e in entries) {
                fees += e.fees
                if (e.id in internal) {
                    // Only the fees leave the user's money; the principal stays theirs.
                    if (e.change.signum() < 0) {
                        moved += e.change.negate() - e.fees
                        moneyOut += e.fees
                    }
                    continue
                }
                if (e.change.signum() > 0) moneyIn += e.change else moneyOut += e.change.negate()
                if (e.status == EntryStatus.GAP) {
                    unexplained += e.change.abs()
                    gaps++
                }
            }
            return Totals(moneyIn, moneyOut, fees, unexplained, gaps, moved, entries.size)
        }
    }
}

fun monthly(entries: List<Entry>, internal: Set<String> = emptySet(), zone: ZoneId = ZoneId.systemDefault()):
    List<Pair<YearMonth, Totals>> =
    entries.groupBy { YearMonth.from(Instant.ofEpochMilli(it.time).atZone(zone)) }
        .toSortedMap(compareByDescending { it })
        .map { (month, list) -> month to Totals.of(list, internal) }

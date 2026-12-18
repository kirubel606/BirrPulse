package com.mysuperapp.data

import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

enum class BillRepeat(val label: String) {
    ONCE("One time"), WEEKLY("Weekly"), MONTHLY("Monthly")
}

data class Bill(
    val id: Long = 0,
    val name: String,
    val amount: BigDecimal?,
    val due: LocalDate,
    val repeat: BillRepeat,
    val reminderDays: Int?,
    val billingDay: Int = due.dayOfMonth,
    val paid: Boolean = false,
    val notified: Boolean = false,
) {
    fun markPaid(): Bill {
        val next = when (repeat) {
            BillRepeat.ONCE -> return copy(paid = true)
            BillRepeat.WEEKLY -> due.plusWeeks(1)
            BillRepeat.MONTHLY -> YearMonth.from(due).plusMonths(1).let { it.atDay(minOf(billingDay, it.lengthOfMonth())) }
        }
        return copy(due = next, notified = false)
    }
}

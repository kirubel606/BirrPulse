package com.mysuperapp.data

import java.math.BigDecimal
import java.time.LocalDate

/** Something the user is saving up for. Crossed off (doneAt set) once it's bought or paid. */
data class Goal(
    val id: Long = 0,
    val title: String,
    val amount: BigDecimal,
    val deadline: LocalDate? = null,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val doneAt: Long? = null,
) {
    val done: Boolean get() = doneAt != null
}

package com.github.melancholic.fintrace.core.domain.statistic

import java.time.DayOfWeek
import java.time.LocalDate

data class Weekdays(
    val from: LocalDate,
    val to: LocalDate,
    val weekdays: List<WeekdayRow>,
    val day: WeekdayDay? = null,
) {
    companion object {
        fun empty(from: LocalDate, to: LocalDate) =
            Weekdays(from, to, DayOfWeek.entries.map { WeekdayRow(it, 0, CurrencyAmounts.EMPTY) })
    }
}

data class WeekdayRow(
    val weekday: DayOfWeek,
    val days: Int,
    val average: CurrencyAmounts,
)

data class WeekdayDay(
    val date: LocalDate,
    val weekday: DayOfWeek,
    val expense: CurrencyAmounts,
)

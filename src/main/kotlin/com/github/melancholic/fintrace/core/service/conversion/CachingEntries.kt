package com.github.melancholic.fintrace.core.service.conversion

import java.math.BigDecimal
import java.time.LocalDate
import java.util.*

data class HistoricalRateKey(
    val currency: String,
    val year: Int
)

class HistoricalRates private constructor(
    private val days: IntArray,
    private val rates: Array<BigDecimal>,
) {
    fun floor(on: LocalDate): Rate? {
        val i = days.binarySearch(Math.toIntExact(on.toEpochDay()))
        // If element not found, `binarySearch` returns inverted insertion point (-insertion point - 1), but we need a previous one
        val at = if (i >= 0) i else -i - 2
        return if (at >= 0) {
            Rate(rates[at], LocalDate.ofEpochDay(days[at].toLong()))
        } else {
            null
        }
    }

    fun last(): Rate? = days.lastOrNull()?.let { day -> Rate(rates.last(), LocalDate.ofEpochDay(day.toLong())) }

    fun lastDate(): LocalDate? = days.lastOrNull()?.let { LocalDate.ofEpochDay(it.toLong()) }

    fun mergedWith(fresh: List<ExchangeRate>): HistoricalRates {
        if (fresh.isEmpty()) return this
        val merged = TreeMap<LocalDate, BigDecimal>()
        days.forEachIndexed { i, day -> merged[LocalDate.ofEpochDay(day.toLong())] = rates[i] }
        fresh.forEach { merged[it.date] = it.rate }
        require(merged.firstKey().year == merged.lastKey().year) {
            "Rates span several years (${merged.firstKey().year}..${merged.lastKey().year})"
        }
        return fromSorted(merged)
    }

    companion object {
        val EMPTY = HistoricalRates(IntArray(0), emptyArray())

        fun of(rates: List<ExchangeRate>): HistoricalRates {
            if (rates.isEmpty()) return EMPTY
            require(rates.map { it.currency }.distinct().size == 1) { "Rates of several currencies in one year" }
            require(rates.map { it.date }.distinct().size == rates.size) { "Rates with duplicated dates" }
            return EMPTY.mergedWith(rates)
        }

        private fun fromSorted(byDate: TreeMap<LocalDate, BigDecimal>) = HistoricalRates(
            byDate.keys.map { Math.toIntExact(it.toEpochDay()) }.toIntArray(),
            byDate.values.toTypedArray()
        )
    }
}

data class Rate(
    val value: BigDecimal,
    val date: LocalDate
)

data class ConvertableCurrency(
    val code: String,
    val name: String,
    val startDate: LocalDate,
    val endDate: LocalDate,
)

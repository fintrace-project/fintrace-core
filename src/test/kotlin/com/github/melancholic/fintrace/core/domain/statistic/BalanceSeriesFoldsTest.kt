package com.github.melancholic.fintrace.core.domain.statistic

import com.github.melancholic.fintrace.core.domain.entity.BalanceSeriesRow
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.assertEquals

/** A balance series' buckets and the date each converts at (M3 D5): no Spring, no database. */
class BalanceSeriesFoldsTest {

    @Test
    fun `a balance converts at its bucket's end`() {
        val dates = mutableListOf<LocalDate>()
        listOf(row("2026-01-01"), row("2026-02-01"))
            .toSeriesBuckets(Granularity.MONTH, LocalDate.parse("2026-02-28"), "EUR", recording(dates))

        assertEquals(listOf(LocalDate.parse("2026-01-31"), LocalDate.parse("2026-02-28")), dates)
    }

    @Test
    fun `the last bucket converts at to, not at the month's end`() {
        val dates = mutableListOf<LocalDate>()
        val buckets = listOf(row("2026-01-01"), row("2026-02-01"))
            .toSeriesBuckets(Granularity.MONTH, LocalDate.parse("2026-02-10"), "EUR", recording(dates))

        assertEquals(listOf(LocalDate.parse("2026-01-31"), LocalDate.parse("2026-02-10")), dates)
        assertEquals(LocalDate.parse("2026-02-10"), buckets.last().balance.converted!!.ratesAsOf)
    }

    private fun recording(dates: MutableList<LocalDate>): Converter = { amount, date ->
        dates += date
        ConvertibleAmount(amount.currency, amount.total, amount.total * BigDecimal("2"), date)
    }

    private fun row(start: String) = BalanceSeriesRow(LocalDate.parse(start), "USD", BigDecimal("100.0000"))
}

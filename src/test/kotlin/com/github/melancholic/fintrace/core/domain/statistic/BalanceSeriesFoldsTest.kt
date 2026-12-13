package com.github.melancholic.fintrace.core.domain.statistic

import com.github.melancholic.fintrace.core.domain.entity.BalanceSeriesRow
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A balance series' buckets, their change and the date each converts at (M3 D5): no Spring, no database. */
class BalanceSeriesFoldsTest {

    private val feb28 = LocalDate.parse("2026-02-28")
    private val dec31 = LocalDate.parse("2025-12-31")

    @Test
    fun `a balance converts at its bucket's end, its start at the previous bucket's end`() {
        val dates = mutableListOf<LocalDate>()
        listOf(row("2026-01-01", "100"), row("2026-02-01", "100"))
            .toSeriesBuckets(Granularity.MONTH, feb28, opening(dec31, "0"), "EUR", recording(dates))

        assertEquals(
            listOf(LocalDate.parse("2026-01-31"), LocalDate.parse("2026-02-28"), LocalDate.parse("2026-01-31")),
            dates
        )
    }

    @Test
    fun `the last bucket converts at to, not at the month's end`() {
        val dates = mutableListOf<LocalDate>()
        val buckets = listOf(row("2026-02-01", "100"))
            .toSeriesBuckets(
                Granularity.MONTH,
                LocalDate.parse("2026-02-10"),
                opening(LocalDate.parse("2026-01-31"), "0"),
                "EUR",
                recording(dates)
            )

        assertEquals(listOf(LocalDate.parse("2026-02-10")), dates)
        assertEquals(LocalDate.parse("2026-02-10"), buckets.last().balance.converted!!.ratesAsOf)
    }

    @Test
    fun `the opening is not a bucket`() {
        val buckets = listOf(row("2026-01-01", "80"))
            .toSeriesBuckets(Granularity.MONTH, feb28, opening(dec31, "50"), "EUR", recording(mutableListOf()))

        assertEquals(listOf(LocalDate.parse("2026-01-01")), buckets.map { it.start })
    }

    @Test
    fun `each bucket's change is measured from the previous bucket's end`() {
        val buckets = listOf(row("2026-01-01", "80"), row("2026-02-01", "60"))
            .toSeriesBuckets(Granularity.MONTH, feb28, opening(dec31, "50"), "EUR", recording(mutableListOf()))

        val (january, february) = buckets.map { it.balance.byCurrency.single() }
        assertAmount("30", january.change)
        assertAmount("0.6", january.changeRatio)
        assertAmount("-20", february.change)
        assertAmount("-0.25", february.changeRatio)
    }

    @Test
    fun `an opening inside the first bucket converts at its own day`() {
        val dates = mutableListOf<LocalDate>()
        val bucket = listOf(row("2026-01-01", "80"))
            .toSeriesBuckets(
                Granularity.YEAR,
                feb28,
                opening(LocalDate.parse("2026-01-10"), "50"),
                "EUR",
                recording(dates)
            )
            .single()

        assertAmount("30", bucket.balance.byCurrency.single().change)
        assertEquals(listOf(feb28, LocalDate.parse("2026-01-10")), dates)
    }

    @Test
    fun `a change from zero has no ratio`() {
        val bucket = listOf(row("2026-01-01", "80"))
            .toSeriesBuckets(Granularity.MONTH, feb28, opening(dec31, "0"), "EUR", recording(mutableListOf()))
            .single()

        assertAmount("80", bucket.balance.byCurrency.single().change)
        assertNull(bucket.balance.byCurrency.single().changeRatio)
        assertNull(bucket.balance.converted!!.changeRatio)
    }

    @Test
    fun `a currency missing from the opening starts from zero`() {
        val empty = SeriesOpening(dec31, listOf(BalanceSeriesRow(dec31, null, null)))
        val bucket = listOf(row("2026-01-01", "80"))
            .toSeriesBuckets(Granularity.MONTH, feb28, empty, "EUR", recording(mutableListOf()))
            .single()

        assertAmount("80", bucket.balance.byCurrency.single().change)
    }

    @Test
    fun `the converted change takes each end at its own date's rate`() {
        val rates = mapOf(dec31 to BigDecimal("2"), LocalDate.parse("2026-01-31") to BigDecimal("3"))
        val convert: Converter = { amount, date ->
            ConvertibleAmount(amount.currency, amount.total, amount.total * rates.getValue(date), date)
        }
        val bucket = listOf(row("2026-01-01", "80"))
            .toSeriesBuckets(Granularity.MONTH, feb28, opening(dec31, "50"), "EUR", convert)
            .single()

        val converted = bucket.balance.converted!!
        assertAmount("240", converted.total)
        assertAmount("140", converted.change)
        assertAmount("1.4", converted.changeRatio)
        assertEquals(dec31, converted.ratesAsOf)
    }

    @Test
    fun `a start that did not convert leaves the total whole and answers no converted change`() {
        val jan31 = LocalDate.parse("2026-01-31")
        val convert: Converter = { amount, date ->
            if (date == jan31) {
                ConvertibleAmount(amount.currency, amount.total, amount.total * BigDecimal("2"), date)
            } else {
                ConvertibleAmount(amount.currency, amount.total, null, null)
            }
        }
        val bucket = listOf(row("2026-01-01", "80"))
            .toSeriesBuckets(Granularity.MONTH, feb28, opening(dec31, "50"), "EUR", convert)
            .single()

        val converted = bucket.balance.converted!!
        assertAmount("160", converted.total)
        assertEquals(listOf("USD"), converted.coveredCurrencies)
        assertNull(converted.change)
        assertNull(converted.changeRatio)
        assertEquals(jan31, converted.ratesAsOf)
        assertAmount("30", bucket.balance.byCurrency.single().change)
    }

    @Test
    fun `the totals measure the last bucket from the opening`() {
        val totals = listOf(row("2026-01-01", "80"), row("2026-02-01", "60"))
            .toSeriesTotals(Granularity.MONTH, feb28, opening(dec31, "50"), "EUR", recording(mutableListOf()))

        val usd = totals.byCurrency.single()
        assertAmount("60", usd.total)
        assertAmount("10", usd.change)
        assertAmount("0.2", usd.changeRatio)
        assertAmount("20", totals.converted!!.change)
    }

    @Test
    fun `the opening converts at its own day`() {
        val dates = mutableListOf<LocalDate>()
        val amounts = opening(LocalDate.parse("2026-01-10"), "50").toAmounts("EUR", recording(dates))

        assertAmount("50", amounts.byCurrency.single().total)
        assertAmount("100", amounts.converted!!.total)
        assertEquals(listOf(LocalDate.parse("2026-01-10")), dates)
    }

    private fun assertAmount(expected: String, actual: BigDecimal?) =
        assertEquals(0, BigDecimal(expected).compareTo(actual), "expected $expected, was $actual")

    private fun recording(dates: MutableList<LocalDate>): Converter = { amount, date ->
        dates += date
        ConvertibleAmount(amount.currency, amount.total, amount.total * BigDecimal("2"), date)
    }

    private fun opening(date: LocalDate, total: String) = SeriesOpening(date, listOf(row(date.toString(), total)))

    private fun row(start: String, total: String) = BalanceSeriesRow(LocalDate.parse(start), "USD", BigDecimal(total))
}

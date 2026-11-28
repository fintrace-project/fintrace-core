package com.github.melancholic.fintrace.core.domain.statistic

import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Sums across `CurrencyAmounts` (3.8c): no Spring, no database. */
class CurrencyAmountsTest {

    @Test
    fun `amounts are summed per currency, ordered by code`() {
        val sum = listOf(
            amounts("USD" to "3", "EUR" to "10"),
            amounts("EUR" to "2.5"),
            amounts("GBP" to "1"),
        ).sumByCurrency()

        assertEquals(amounts("EUR" to "12.5", "GBP" to "1", "USD" to "3"), sum)
    }

    @Test
    fun `nothing to sum is an empty amount`() {
        assertEquals(CurrencyAmounts.EMPTY, emptyList<CurrencyAmounts>().sumByCurrency())
    }

    @Test
    fun `only covered currencies are converted`() {
        val converted = listOf(
            covered("EUR", "100", "100", DAY),
            uncovered("XAU", "2"),
            covered("USD", "110", "100", DAY),
        ).toConvertedAmount("EUR")!!

        assertEquals(listOf("EUR", "USD"), converted.coveredCurrencies)
        assertEquals(listOf("EUR", "USD"), converted.byCurrency.map { it.currency })
        assertEquals(0, BigDecimal("200").compareTo(converted.total))
    }

    @Test
    fun `the target currency is named on the converted amount`() {
        assertEquals("EUR", listOf(covered("USD", "110", "100", DAY)).toConvertedAmount("EUR")!!.currency)
    }

    @Test
    fun `covered currencies are ordered by code`() {
        val converted = listOf(
            covered("USD", "110", "100", DAY),
            covered("EUR", "50", "50", DAY),
        ).toConvertedAmount("EUR")!!

        assertEquals(listOf("EUR", "USD"), converted.coveredCurrencies)
        assertEquals(listOf("EUR", "USD"), converted.byCurrency.map { it.currency })
    }

    @Test
    fun `effective rate is converted over original`() {
        val usd = listOf(covered("USD", "200", "100", DAY)).toConvertedAmount("EUR")!!.byCurrency.single()

        assertEquals(0, BigDecimal("0.5").compareTo(usd.rate))
        assertEquals(0, BigDecimal("100").compareTo(usd.total))
    }

    @Test
    fun `a zero original gives a null rate`() {
        val usd = listOf(
            covered("EUR", "10", "10", DAY),
            covered("USD", "0", "0", DAY),
        ).toConvertedAmount("EUR")!!.byCurrency.single { it.currency == "USD" }

        assertNull(usd.rate)
    }

    @Test
    fun `shares sum to one`() {
        val converted = listOf(
            covered("EUR", "75", "75", DAY),
            covered("USD", "50", "25", DAY),
        ).toConvertedAmount("EUR")!!

        assertEquals(listOf("0.75", "0.25"), converted.byCurrency.map { it.share!!.stripTrailingZeros().toPlainString() })
        assertEquals(0, BigDecimal.ONE.compareTo(converted.byCurrency.sumOf { it.share!! }))
    }

    @Test
    fun `shares of mixed signs sum to one`() {
        val converted = listOf(
            covered("EUR", "150", "150", DAY),
            covered("USD", "-100", "-50", DAY),
        ).toConvertedAmount("EUR")!!

        assertEquals(0, BigDecimal("100").compareTo(converted.total))
        assertEquals(0, BigDecimal("1.5").compareTo(converted.byCurrency[0].share))
        assertEquals(0, BigDecimal("-0.5").compareTo(converted.byCurrency[1].share))
        assertEquals(0, BigDecimal.ONE.compareTo(converted.byCurrency.sumOf { it.share!! }))
    }

    @Test
    fun `shares that do not divide evenly still sum to exactly one`() {
        val converted = listOf(
            covered("EUR", "1", "1", DAY),
            covered("RSD", "117", "1", DAY),
            covered("USD", "1.1", "1", DAY),
        ).toConvertedAmount("EUR")!!

        assertEquals(listOf("0.3334", "0.3333", "0.3333"), converted.byCurrency.map { it.share!!.toPlainString() })
        assertEquals(0, BigDecimal.ONE.compareTo(converted.byCurrency.sumOf { it.share!! }))
    }

    @Test
    fun `negative shares take the remainder rule too`() {
        val converted = listOf(
            covered("EUR", "2", "2", DAY),
            covered("RSD", "-117", "-1", DAY),
            covered("USD", "2.2", "2", DAY),
        ).toConvertedAmount("EUR")!!

        assertEquals(0, BigDecimal.ONE.compareTo(converted.byCurrency.sumOf { it.share!! }))
        assertEquals(listOf("0.6667", "-0.3333", "0.6666"), converted.byCurrency.map { it.share!!.toPlainString() })
    }

    @Test
    fun `converted amounts round to the target's minor units and the total is their sum`() {
        val converted = listOf(
            covered("EUR", "100.005", "100.005", DAY),
            covered("USD", "220", "200.0000000000000000000000000000000002", DAY),
        ).toConvertedAmount("EUR")!!

        assertEquals(listOf("100.00", "200.00"), converted.byCurrency.map { it.total.toPlainString() })
        assertEquals("300.00", converted.total.toPlainString())
    }

    @Test
    fun `a target without minor units rounds to whole units`() {
        val converted = listOf(covered("EUR", "10", "1634.5", DAY)).toConvertedAmount("JPY")!!

        assertEquals("1634", converted.total.toPlainString())
    }

    @Test
    fun `a target outside ISO minor units keeps four places`() {
        val converted = listOf(covered("EUR", "1000", "0.4166666", DAY)).toConvertedAmount("XAU")!!

        assertEquals("0.4167", converted.total.toPlainString())
    }

    @Test
    fun `the rate keeps ten significant digits`() {
        val usd = listOf(covered("USD", "220", "200.0000000000000000000000000000000002", DAY))
            .toConvertedAmount("EUR")!!.byCurrency.single()

        assertEquals("0.9090909091", usd.rate!!.toPlainString())
    }

    @Test
    fun `a zero converted total gives null shares`() {
        val converted = listOf(
            covered("EUR", "100", "100", DAY),
            covered("USD", "-200", "-100", DAY),
        ).toConvertedAmount("EUR")!!

        assertEquals(0, BigDecimal.ZERO.compareTo(converted.total))
        assertTrue(converted.byCurrency.all { it.share == null })
    }

    @Test
    fun `nothing covered gives null converted`() {
        assertNull(listOf(uncovered("XAU", "2"), uncovered("GBP", "10")).toConvertedAmount("EUR"))
        assertNull(emptyList<ConvertibleAmount>().toConvertedAmount("EUR"))
    }

    @Test
    fun `ratesAsOf is the oldest covered rate date`() {
        val converted = listOf(
            covered("EUR", "100", "100", DAY),
            covered("USD", "110", "100", DAY.minusDays(4)),
            covered("RSD", "11700", "100", DAY.minusDays(1)),
        ).toConvertedAmount("EUR")!!

        assertEquals(DAY.minusDays(4), converted.ratesAsOf)
    }

    private fun covered(currency: String, total: String, converted: String, rateDate: LocalDate) =
        ConvertibleAmount(currency, BigDecimal(total), BigDecimal(converted), rateDate)

    private fun uncovered(currency: String, total: String) =
        ConvertibleAmount(currency, BigDecimal(total), null, null)

    private companion object {
        val DAY: LocalDate = LocalDate.of(2026, 3, 31)
    }

    private fun amounts(vararg byCurrency: Pair<String, String>) =
        CurrencyAmounts(byCurrency.map { (currency, total) -> CurrencyAmount(currency, BigDecimal(total).setScale(4)) })
}

package com.github.melancholic.fintrace.core.domain.statistic

import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CurrencyBalanceFoldsTest {

    @Test
    fun `without since there is no change anywhere`() {
        val amounts = listOf(CurrencyBalance("EUR", BigDecimal("100"), null))
            .toCurrencyAmounts("EUR", AS_OF, null, convert)

        assertNull(amounts.byCurrency.single().change)
        assertNull(amounts.byCurrency.single().changeRatio)
        assertNull(amounts.converted!!.change)
        assertNull(amounts.converted.changeRatio)
    }

    @Test
    fun `a currency's change is its total less its start, over the start`() {
        val eur = listOf(CurrencyBalance("EUR", BigDecimal("150.0000"), BigDecimal("120.0000")))
            .toCurrencyAmounts("EUR", AS_OF, SINCE, convert).byCurrency.single()

        assertEquals(BigDecimal("30.0000"), eur.change)
        assertEquals(BigDecimal("0.2500"), eur.changeRatio)
    }

    @Test
    fun `a debt shrinking is a positive ratio`() {
        val eur = listOf(CurrencyBalance("EUR", BigDecimal("-800"), BigDecimal("-1000")))
            .toCurrencyAmounts("EUR", AS_OF, SINCE, convert).byCurrency.single()

        assertEquals(BigDecimal("200"), eur.change)
        assertEquals(BigDecimal("0.2000"), eur.changeRatio)
    }

    @Test
    fun `a zero start has a change but no ratio`() {
        val amounts = listOf(CurrencyBalance("EUR", BigDecimal("80"), BigDecimal.ZERO))
            .toCurrencyAmounts("EUR", AS_OF, SINCE, convert)

        assertEquals(BigDecimal("80"), amounts.byCurrency.single().change)
        assertNull(amounts.byCurrency.single().changeRatio)
        assertNull(amounts.converted!!.changeRatio)
    }

    @Test
    fun `the converted change is the difference of two balances, each at its own date's rate`() {
        val converted = listOf(CurrencyBalance("USD", BigDecimal("100"), BigDecimal("100")))
            .toCurrencyAmounts("EUR", AS_OF, SINCE, convert).converted!!

        assertEquals(BigDecimal("80.00"), converted.total)
        assertEquals(BigDecimal("30.00"), converted.change)
        assertEquals(BigDecimal("0.6000"), converted.changeRatio)
    }

    @Test
    fun `a currency without a rate at since is not covered, total included`() {
        val converted = listOf(
            CurrencyBalance("EUR", BigDecimal("10"), BigDecimal("5")),
            CurrencyBalance("GBP", BigDecimal("40"), BigDecimal("20")),
        ).toCurrencyAmounts("EUR", AS_OF, SINCE, convert).converted!!

        assertEquals(listOf("EUR"), converted.coveredCurrencies)
        assertEquals(BigDecimal("10.00"), converted.total)
        assertEquals(BigDecimal("5.00"), converted.change)
    }

    @Test
    fun `a currency first held after since needs no rate there`() {
        val converted = listOf(CurrencyBalance("GBP", BigDecimal("40"), BigDecimal.ZERO))
            .toCurrencyAmounts("EUR", AS_OF, SINCE, convert).converted!!

        assertEquals(listOf("GBP"), converted.coveredCurrencies)
        assertEquals(BigDecimal("50.00"), converted.change)
        assertEquals(AS_OF, converted.ratesAsOf)
    }

    @Test
    fun `rates as of is the older of the two dates`() {
        val converted = listOf(CurrencyBalance("USD", BigDecimal("100"), BigDecimal("100")))
            .toCurrencyAmounts("EUR", AS_OF, SINCE, convert).converted!!

        assertEquals(SINCE, converted.ratesAsOf)
    }

    private companion object {
        val SINCE: LocalDate = LocalDate.of(2026, 3, 1)
        val AS_OF: LocalDate = LocalDate.of(2026, 3, 31)

        val RATES = mapOf(
            ("USD" to SINCE) to BigDecimal("2.0"),
            ("USD" to AS_OF) to BigDecimal("1.25"),
            ("GBP" to AS_OF) to BigDecimal("0.8"),
        )

        val convert: Converter = { amount, date ->
            val rate = if (amount.currency == "EUR") BigDecimal.ONE else RATES[amount.currency to date]
            ConvertibleAmount(
                amount.currency,
                amount.total,
                rate?.let { amount.total.divide(it, MathContext.DECIMAL128) },
                rate?.let { date }
            )
        }
    }
}

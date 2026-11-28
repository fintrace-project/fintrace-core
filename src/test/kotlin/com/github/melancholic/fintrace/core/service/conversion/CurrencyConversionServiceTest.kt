package com.github.melancholic.fintrace.core.service.conversion

import com.github.benmanes.caffeine.cache.CacheLoader
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CurrencyConversionServiceTest {

    private val loads = mutableListOf<HistoricalRateKey>()
    private val clock = MutableClock(LocalDateTime.of(2026, 1, 9, 12, 0))
    private val rates = listOf(rate("RSD", DAY, "117.00"), rate("RSD", TODAY, "117.20"))
    private val service = CurrencyConversionServiceImpl(
        clock,
        ExchangeRatesStoreImpl(
            cacheManagerOver(CacheLoader { key ->
                loads += key
                HistoricalRates.of(rates.filter { it.currency == key.currency && it.date.year == key.year })
            }),
            conversionProperties(),
            clock,
        ),
    )

    @Test
    fun `an amount is multiplied by the rate of its date`() {
        assertEquals(0, BigDecimal("1170.00").compareTo(service.convertCurrency("EUR", "RSD", BigDecimal("10"), DAY)))
    }

    @Test
    fun `the same currency is the amount itself without a lookup`() {
        val amount = BigDecimal("10.50")

        assertSame(amount, service.convertCurrency("RSD", "RSD", amount, DAY))
        assertTrue(loads.isEmpty())
    }

    @Test
    fun `no rate is no amount`() {
        assertNull(service.convertCurrency("EUR", "GEL", BigDecimal("10"), DAY))
    }

    @Test
    fun `without a date the amount converts at today's rate`() {
        assertEquals(0, BigDecimal("1172.00").compareTo(service.convertCurrency("EUR", "RSD", BigDecimal("10"))))
    }

    private companion object {
        val DAY: LocalDate = LocalDate.of(2026, 1, 5)
        val TODAY: LocalDate = LocalDate.of(2026, 1, 9)
    }
}

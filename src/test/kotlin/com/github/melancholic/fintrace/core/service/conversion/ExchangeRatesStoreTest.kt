package com.github.melancholic.fintrace.core.service.conversion

import com.github.benmanes.caffeine.cache.CacheLoader
import com.github.melancholic.fintrace.core.exception.FrankfurterUnavailableException
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExchangeRatesStoreTest {

    private val loader = ScriptedLoader(
        rate("USD", LocalDate.of(2025, 12, 31), "1.04"),
        rate("USD", FRI, "1.10"),
        rate("RSD", FRI, "117.00"),
        rate("JPY", FRI, "160"),
    )
    private val clock = MutableClock(LocalDateTime.of(2026, 1, 20, 12, 0))
    private val store = ExchangeRatesStoreImpl(cacheManagerOver(loader), conversionProperties(), clock)

    @Test
    fun `the base currency is one without a load`() {
        assertEquals(Rate(BigDecimal.ONE, FRI), store.getBaseExchangeRate("EUR", FRI))
        assertTrue(loader.loads.isEmpty())
    }

    @Test
    fun `a day with its own rate converts at it`() {
        assertEquals(Rate(BigDecimal("1.10"), FRI), store.getBaseExchangeRate("USD", FRI))
    }

    @Test
    fun `a weekend converts at the Friday before`() {
        assertEquals(Rate(BigDecimal("1.10"), FRI), store.getBaseExchangeRate("USD", FRI.plusDays(2)))
    }

    @Test
    fun `early January falls back to the previous year's last rate`() {
        assertEquals(
            Rate(BigDecimal("1.04"), LocalDate.of(2025, 12, 31)),
            store.getBaseExchangeRate("USD", LocalDate.of(2026, 1, 2)),
        )
    }

    @Test
    fun `a rate fourteen days old still counts`() {
        assertEquals(Rate(BigDecimal("1.10"), FRI), store.getBaseExchangeRate("USD", FRI.plusDays(14)))
    }

    @Test
    fun `a rate older than fourteen days is no rate`() {
        assertNull(store.getBaseExchangeRate("USD", FRI.plusDays(15)))
    }

    @Test
    fun `a currency without rates has no rate`() {
        assertNull(store.getBaseExchangeRate("GEL", FRI))
    }

    @Test
    fun `the same currency converts at one`() {
        assertEquals(Rate(BigDecimal.ONE, FRI), store.getExchangeRate("RSD", "RSD", FRI))
        assertTrue(loader.loads.isEmpty())
    }

    @Test
    fun `a cross rate divides the two base rates`() {
        val usdToRsd = store.getExchangeRate("USD", "RSD", FRI)!!

        assertEquals(BigDecimal("117.00").divide(BigDecimal("1.10"), MathContext.DECIMAL128), usdToRsd.value)
        assertEquals(FRI, usdToRsd.date)
    }

    @Test
    fun `converting into the base currency inverts the rate`() {
        assertEquals(
            BigDecimal.ONE.divide(BigDecimal("1.10"), MathContext.DECIMAL128),
            store.getExchangeRate("USD", "EUR", FRI)!!.value,
        )
    }

    @Test
    fun `a small cross rate keeps its precision`() {
        assertEquals(0, BigDecimal("0.00625").compareTo(store.getExchangeRate("JPY", "EUR", FRI)!!.value))
    }

    @Test
    fun `a cross rate is dated by its staler side`() {
        loader.add(rate("RSD", FRI.plusDays(3), "117.10"))

        assertEquals(FRI, store.getExchangeRate("USD", "RSD", FRI.plusDays(3))!!.date)
    }

    @Test
    fun `a cross rate with a side missing is no rate`() {
        assertNull(store.getExchangeRate("USD", "GEL", FRI))
        assertNull(store.getExchangeRate("GEL", "USD", FRI))
    }

    @Test
    fun `the provider down is no rate, not an error`() {
        loader.failing = true

        assertNull(store.getBaseExchangeRate("USD", FRI))
    }

    @Test
    fun `after a failed load no load is tried until retryAfter has passed`() {
        loader.failing = true
        store.getBaseExchangeRate("USD", FRI)
        val attempts = loader.loads.size

        clock.now = clock.now.plusSeconds(59)
        assertNull(store.getBaseExchangeRate("RSD", FRI))
        assertEquals(attempts, loader.loads.size)

        loader.failing = false
        clock.now = clock.now.plusSeconds(2)
        assertEquals(Rate(BigDecimal("117.00"), FRI), store.getBaseExchangeRate("RSD", FRI))
    }

    @Test
    fun `while loads are paused a cached year still converts`() {
        store.getBaseExchangeRate("USD", FRI)
        loader.failing = true
        store.getBaseExchangeRate("RSD", FRI)

        assertEquals(Rate(BigDecimal("1.10"), FRI), store.getBaseExchangeRate("USD", FRI))
    }

    private class ScriptedLoader(
        vararg rates: ExchangeRate
    ) : CacheLoader<HistoricalRateKey, HistoricalRates> {
        private val rates = rates.toMutableList()
        val loads = mutableListOf<HistoricalRateKey>()
        var failing = false

        fun add(rate: ExchangeRate) {
            rates += rate
        }

        override fun load(key: HistoricalRateKey): HistoricalRates {
            loads += key
            if (failing) throw FrankfurterUnavailableException()
            return HistoricalRates.of(rates.filter { it.currency == key.currency && it.date.year == key.year })
        }
    }

    private companion object {
        val FRI: LocalDate = LocalDate.of(2026, 1, 9)
    }
}

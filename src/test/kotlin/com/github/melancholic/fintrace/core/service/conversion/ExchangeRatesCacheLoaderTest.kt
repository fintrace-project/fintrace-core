package com.github.melancholic.fintrace.core.service.conversion

import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ExchangeRatesCacheLoaderTest {

    private val provider = FakeRatesProvider(
        listOf(
            rate("USD", LocalDate.of(2024, 3, 1), "1.08"),
            rate("USD", LocalDate.of(2026, 11, 20), "1.10"),
            rate("RSD", LocalDate.of(2024, 3, 1), "117.00"),
        )
    )
    private val clock = MutableClock(LocalDateTime.of(2026, 11, 28, 10, 0))
    private val loader = ExchangeRatesCacheLoaderImpl(provider, conversionProperties(), clock)

    @Test
    fun `a past year is asked for whole, for its currency only, against the base`() {
        val year = loader.load(HistoricalRateKey("USD", 2024))

        assertEquals(
            listOf(RatesRequest("EUR", setOf("USD"), LocalDate.of(2024, 1, 1), LocalDate.of(2024, 12, 31))),
            provider.requests,
        )
        assertEquals(Rate(BigDecimal("1.08"), LocalDate.of(2024, 3, 1)), year.last())
    }

    @Test
    fun `the current year is asked for up to today`() {
        val year = loader.load(HistoricalRateKey("USD", 2026))

        assertEquals(LocalDate.of(2026, 1, 1), provider.requests.single().from)
        assertEquals(LocalDate.of(2026, 11, 28), provider.requests.single().to)
        assertEquals(LocalDate.of(2026, 11, 20), year.lastDate())
    }

    @Test
    fun `the first year starts at the history's begin date`() {
        val loader = ExchangeRatesCacheLoaderImpl(provider, conversionProperties(beginDate = LocalDate.of(2000, 6, 15)), clock)

        loader.load(HistoricalRateKey("USD", 2000))

        assertEquals(LocalDate.of(2000, 6, 15), provider.requests.single().from)
    }

    @Test
    fun `a year before the history is EMPTY without a request`() {
        assertSame(HistoricalRates.EMPTY, loader.load(HistoricalRateKey("USD", 1999)))
        assertTrue(provider.requests.isEmpty())
    }

    @Test
    fun `a future year is EMPTY without a request`() {
        assertSame(HistoricalRates.EMPTY, loader.load(HistoricalRateKey("USD", 2027)))
        assertTrue(provider.requests.isEmpty())
    }

    @Test
    fun `a year with no rates is EMPTY`() {
        assertNull(loader.load(HistoricalRateKey("USD", 2010)).last())
    }

    @Test
    fun `rows of another currency in the answer are ignored`() {
        provider.rates = listOf(rate("USD", LocalDate.of(2024, 3, 1), "1.08"))
        val leaky = object : ExchangeRatesProvider by provider {
            override fun getExchangeRates(
                baseCurrency: String,
                currencies: Set<String>,
                from: LocalDate,
                to: LocalDate
            ) = ExchangeRates(baseCurrency, from, to, provider.rates + rate("RSD", LocalDate.of(2024, 3, 2), "117.00"))
        }

        val year = ExchangeRatesCacheLoaderImpl(leaky, conversionProperties(), clock).load(HistoricalRateKey("USD", 2024))

        assertEquals(LocalDate.of(2024, 3, 1), year.lastDate())
    }
}

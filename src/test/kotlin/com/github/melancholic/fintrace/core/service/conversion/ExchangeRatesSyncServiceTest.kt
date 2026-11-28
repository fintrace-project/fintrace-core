package com.github.melancholic.fintrace.core.service.conversion

import com.github.benmanes.caffeine.cache.CacheLoader
import com.github.melancholic.fintrace.core.config.ConversionProperties
import com.github.melancholic.fintrace.core.dao.StatisticDAO
import com.github.melancholic.fintrace.core.exception.FrankfurterUnavailableException
import org.junit.jupiter.api.Test
import java.lang.reflect.Proxy
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ExchangeRatesSyncServiceTest {

    private val provider = FakeRatesProvider(
        listOf(
            rate("USD", LocalDate.of(2024, 3, 1), "1.08"),
            rate("USD", LocalDate.of(2026, 3, 2), "1.09"),
            rate("RSD", LocalDate.of(2026, 3, 2), "117.00"),
            rate("USD", TODAY, "1.10"),
        )
    )
    private val clock = MutableClock(LocalDateTime.of(2026, 11, 27, 12, 0))
    private val cacheManager = cacheManagerOver(CacheLoader { HistoricalRates.EMPTY })
    private var used = setOf("EUR", "USD", "RSD")
    private val currenciesProvider = FakeCurrenciesProvider(
        setOf(RSD, ConvertableCurrency("USD", "United States Dollar", LocalDate.of(1999, 1, 4), TODAY))
    )
    private val currenciesCache = currenciesCacheManager()

    @Test
    fun `the warm-up loads every used currency but the base, from the history's start to today`() {
        service().loadHistoricalCache()

        assertEquals(
            listOf(RatesRequest("EUR", setOf("USD", "RSD"), LocalDate.of(2000, 1, 1), TODAY)),
            provider.requests,
        )
        assertEquals(LocalDate.of(2024, 3, 1), cached("USD", 2024)?.lastDate())
        assertEquals(TODAY, cached("USD", 2026)?.lastDate())
        assertEquals(LocalDate.of(2026, 3, 2), cached("RSD", 2026)?.lastDate())
    }

    @Test
    fun `the warm-up is off unless startup preload is set`() {
        service(conversionProperties(startupPreload = false)).loadHistoricalCache()

        assertTrue(provider.requests.isEmpty())
    }

    @Test
    fun `nothing used but the base means no request`() {
        used = setOf("EUR")

        service().loadHistoricalCache()

        assertTrue(provider.requests.isEmpty())
    }

    @Test
    fun `the provider down leaves the cache as it was and throws nothing`() {
        provider.failure = FrankfurterUnavailableException()

        service().loadHistoricalCache()

        assertEquals(0, cacheManager.cache().estimatedSize())
    }

    @Test
    fun `the current-year refresh asks for this year and replaces its entries`() {
        cacheManager.replace(mapOf(USD_2026 to HistoricalRates.of(listOf(rate("USD", LocalDate.of(2026, 3, 2), "9.99")))))

        service().refreshCurrentYear()

        assertEquals(
            listOf(RatesRequest("EUR", setOf("USD", "RSD"), LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31))),
            provider.requests,
        )
        assertEquals(Rate(BigDecimal("1.09"), LocalDate.of(2026, 3, 2)), cached("USD", 2026)?.floor(LocalDate.of(2026, 3, 2)))
    }

    @Test
    fun `the today refresh asks for today's rates of the cached currencies`() {
        cacheManager.replace(mapOf(USD_2026 to HistoricalRates.of(listOf(rate("USD", LocalDate.of(2026, 3, 2), "1.09")))))

        service().refreshToday()

        assertEquals(listOf(RatesRequest("EUR", setOf("USD"), TODAY, TODAY)), provider.requests)
        assertEquals(Rate(BigDecimal("1.10"), TODAY), cached("USD", 2026)?.floor(TODAY))
        assertEquals(Rate(BigDecimal("1.09"), LocalDate.of(2026, 3, 2)), cached("USD", 2026)?.floor(LocalDate.of(2026, 3, 2)))
    }

    @Test
    fun `the today refresh with nothing cached makes no request`() {
        service().refreshToday()

        assertTrue(provider.requests.isEmpty())
    }

    @Test
    fun `the today refresh merges only into years already cached`() {
        cacheManager.replace(mapOf(HistoricalRateKey("USD", 2024) to HistoricalRates.EMPTY))

        service().refreshToday()

        assertNull(cached("USD", 2026))
    }

    @Test
    fun `the today refresh with the provider down keeps the cached year`() {
        val year = HistoricalRates.of(listOf(rate("USD", LocalDate.of(2026, 3, 2), "1.09")))
        cacheManager.replace(mapOf(USD_2026 to year))
        provider.failure = FrankfurterUnavailableException()

        service().refreshToday()

        assertSame(year, cached("USD", 2026))
    }

    @Test
    fun `the warm-up fills the convertable currencies`() {
        service().loadHistoricalCache()

        assertEquals(setOf("RSD", "USD"), currenciesCache.cache().asMap().keys)
        assertEquals(RSD, currenciesCache.cache().getIfPresent("RSD"))
    }

    @Test
    fun `the warm-up still loads the rates when the currency list cannot be loaded`() {
        currenciesProvider.failure = FrankfurterUnavailableException()

        service().loadHistoricalCache()

        assertEquals(setOf("USD", "RSD"), provider.requests.single().currencies)
        assertEquals(TODAY, cached("USD", 2026)?.lastDate())
    }

    @Test
    fun `the warm-up asks only for currencies on the list`() {
        currenciesProvider.currencies = setOf(RSD)

        service().loadHistoricalCache()

        assertEquals(setOf("RSD"), provider.requests.single().currencies)
    }

    @Test
    fun `the convertable currencies are filled even with the rate preload off`() {
        service(conversionProperties(startupPreload = false)).loadHistoricalCache()

        assertEquals(1, currenciesProvider.calls)
        assertEquals(setOf("RSD", "USD"), currenciesCache.cache().asMap().keys)
        assertTrue(provider.requests.isEmpty())
    }

    @Test
    fun `the current-year refresh refreshes the convertable currencies too`() {
        service().refreshCurrentYear()

        assertEquals(1, currenciesProvider.calls)
        assertEquals(setOf("RSD", "USD"), currenciesCache.cache().asMap().keys)
    }

    private fun service(properties: ConversionProperties = conversionProperties()) =
        ExchangeRatesSyncServiceImpl(
            properties,
            clock,
            provider,
            currenciesProvider,
            cacheManager,
            statisticDao(),
            currenciesCache,
        )

    private fun cached(currency: String, year: Int) =
        cacheManager.cache().getIfPresent(HistoricalRateKey(currency, year))

    private fun statisticDao(): StatisticDAO =
        Proxy.newProxyInstance(StatisticDAO::class.java.classLoader, arrayOf(StatisticDAO::class.java)) { _, method, _ ->
            if (method.name == "getUsedCurrencies") used else error("${method.name} is not used here")
        } as StatisticDAO

    private companion object {
        val TODAY: LocalDate = LocalDate.of(2026, 11, 27)
        val USD_2026 = HistoricalRateKey("USD", 2026)
        val RSD = ConvertableCurrency("RSD", "Serbian Dinar", LocalDate.of(2000, 1, 3), TODAY)
    }
}

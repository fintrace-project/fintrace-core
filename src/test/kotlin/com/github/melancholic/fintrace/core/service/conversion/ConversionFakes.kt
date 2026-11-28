package com.github.melancholic.fintrace.core.service.conversion

import com.github.benmanes.caffeine.cache.CacheLoader
import com.github.benmanes.caffeine.cache.Caffeine
import com.github.melancholic.fintrace.core.config.ConversionProperties
import com.github.melancholic.fintrace.core.config.ConversionProperties.ConversionHistoryProperties
import com.github.melancholic.fintrace.core.util.TimestampProvider
import java.math.BigDecimal
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Period

internal fun conversionProperties(
    startupPreload: Boolean = true,
    beginDate: LocalDate = LocalDate.of(2000, 1, 1),
    retryAfter: Duration = Duration.ofMinutes(1),
) = ConversionProperties(
    baseCurrency = "EUR",
    lookupRateInterval = Period.ofDays(14),
    retryAfter = retryAfter,
    history = ConversionHistoryProperties(startupPreload = startupPreload, beginDate = beginDate),
)

internal fun rate(currency: String, date: LocalDate, value: String) = ExchangeRate(currency, date, BigDecimal(value))

internal class MutableClock(var now: LocalDateTime) : TimestampProvider {
    override fun now(): LocalDateTime = now
    override fun today(): LocalDate = now.toLocalDate()
}

internal data class RatesRequest(val base: String, val currencies: Set<String>, val from: LocalDate, val to: LocalDate)

internal class FakeRatesProvider(rates: List<ExchangeRate> = emptyList()) : ExchangeRatesProvider {
    val requests = mutableListOf<RatesRequest>()
    var rates: List<ExchangeRate> = rates
    var failure: RuntimeException? = null

    override fun getExchangeRates(
        baseCurrency: String,
        currencies: Set<String>,
        from: LocalDate,
        to: LocalDate
    ): ExchangeRates {
        requests += RatesRequest(baseCurrency, currencies, from, to)
        failure?.let { throw it }
        return ExchangeRates(
            baseCurrency,
            from,
            to,
            rates.filter { it.currency in currencies && !it.date.isBefore(from) && !it.date.isAfter(to) },
        )
    }

    override fun getExchangeRatesAsOfDate(baseCurrency: String, currencies: Set<String>, at: LocalDate) =
        getExchangeRates(baseCurrency, currencies, at, at)
}

internal class FakeCurrenciesProvider(var currencies: Set<ConvertableCurrency> = emptySet()) :
    ConvertableCurrenciesProvider {
    var calls = 0
    var failure: RuntimeException? = null

    override fun getConvertableCurrencies(): Set<ConvertableCurrency> {
        calls++
        failure?.let { throw it }
        return currencies
    }
}

internal fun currenciesCacheManager() =
    ConvertableCurrenciesCacheManagerImpl(Caffeine.newBuilder().build<String, ConvertableCurrency>())

internal fun cacheManagerOver(loader: CacheLoader<HistoricalRateKey, HistoricalRates>) =
    ExchangeRatesCacheManagerImpl(Caffeine.newBuilder().build(loader))

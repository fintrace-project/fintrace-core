package com.github.melancholic.fintrace.core.service.conversion

import com.github.benmanes.caffeine.cache.CacheLoader
import com.github.melancholic.fintrace.core.config.ConversionProperties
import com.github.melancholic.fintrace.core.util.TimestampProvider
import org.springframework.stereotype.Service
import java.time.LocalDate

sealed interface ExchangeRatesCacheLoader : CacheLoader<HistoricalRateKey, HistoricalRates>

@Service
class ExchangeRatesCacheLoaderImpl(
    val exchangeRatesProvider: ExchangeRatesProvider,
    val conversionProperties: ConversionProperties,
    val timestampProvider: TimestampProvider
) : ExchangeRatesCacheLoader {

    override fun load(key: HistoricalRateKey): HistoricalRates {
        val (from, to) = loadableSpan(key) ?: return HistoricalRates.EMPTY
        return HistoricalRates.of(fetch(key.currency, from, to))
    }

    private fun loadableSpan(key: HistoricalRateKey): Pair<LocalDate, LocalDate>? {
        val from = maxOf(LocalDate.of(key.year, 1, 1), conversionProperties.history.beginDate)
        val to = minOf(LocalDate.of(key.year, 12, 31), timestampProvider.today(RATES_ZONE))
        return if (from.isAfter(to)) null else from to to
    }

    private fun fetch(
        currency: String,
        from: LocalDate,
        to: LocalDate
    ): List<ExchangeRate> = exchangeRatesProvider.getExchangeRates(conversionProperties.baseCurrency, setOf(currency), from, to)
        .rates
        .filter { it.currency == currency }
}

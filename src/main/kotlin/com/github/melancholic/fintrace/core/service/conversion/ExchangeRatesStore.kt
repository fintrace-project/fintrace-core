package com.github.melancholic.fintrace.core.service.conversion

import com.github.melancholic.fintrace.core.config.ConversionProperties
import com.github.melancholic.fintrace.core.exception.FrankfurterUnavailableException
import com.github.melancholic.fintrace.core.util.TimestampProvider
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Service
import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDate
import java.time.LocalDateTime

sealed interface ExchangeRatesStore {
    fun getBaseExchangeRate(targetCurrency: String, date: LocalDate): Rate?
    fun getExchangeRate(
        sourceCurrency: String,
        targetCurrency: String,
        date: LocalDate
    ): Rate?
}

@Service
class ExchangeRatesStoreImpl(
    private val cacheManager: ExchangeRatesCacheManager,
    private val conversionProperties: ConversionProperties,
    private val timestampProvider: TimestampProvider,
) : ExchangeRatesStore {

    @Volatile
    private var loadsPausedUntil: LocalDateTime = LocalDateTime.MIN

    override fun getBaseExchangeRate(targetCurrency: String, date: LocalDate): Rate? {
        if (targetCurrency == conversionProperties.baseCurrency) return Rate(BigDecimal.ONE, date)
        val found = yearRates(HistoricalRateKey(targetCurrency, date.year))?.floor(date)
            ?: yearRates(HistoricalRateKey(targetCurrency, date.year - 1))?.last()
        return found?.takeIf { !it.date.isBefore(date.minus(conversionProperties.lookupRateInterval)) }
    }

    private fun yearRates(key: HistoricalRateKey): HistoricalRates? {
        val cache = cacheManager.cache()
        if (timestampProvider.now().isBefore(loadsPausedUntil)) return cache.getIfPresent(key)
        return try {
            cache.get(key)
        } catch (e: FrankfurterUnavailableException) {
            loadsPausedUntil = timestampProvider.now().plus(conversionProperties.retryAfter)
            log.warn(e) { "Exchange rates for $key unavailable; loads paused until $loadsPausedUntil" }
            cache.getIfPresent(key)
        }
    }

    override fun getExchangeRate(
        sourceCurrency: String,
        targetCurrency: String,
        date: LocalDate
    ): Rate? {
        if (sourceCurrency == targetCurrency) return Rate(BigDecimal.ONE, date)
        val from = getBaseExchangeRate(sourceCurrency, date) ?: return null
        val to = getBaseExchangeRate(targetCurrency, date) ?: return null
        return Rate(
            value = to.value.divide(from.value, MathContext.DECIMAL128),
            date = minOf(from.date, to.date),
        )
    }

    private companion object {
        private val log = KotlinLogging.logger {}
    }
}

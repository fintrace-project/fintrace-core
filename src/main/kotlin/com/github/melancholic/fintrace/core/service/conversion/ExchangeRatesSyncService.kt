package com.github.melancholic.fintrace.core.service.conversion

import com.github.melancholic.fintrace.core.config.ConversionProperties
import com.github.melancholic.fintrace.core.dao.StatisticDAO
import com.github.melancholic.fintrace.core.exception.FrankfurterUnavailableException
import com.github.melancholic.fintrace.core.util.TimestampProvider
import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.boot.context.event.ApplicationStartedEvent
import org.springframework.context.event.EventListener
import org.springframework.scheduling.annotation.Async
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import java.time.LocalDate
import kotlin.system.measureTimeMillis

sealed interface ExchangeRatesSyncService

@Service
class ExchangeRatesSyncServiceImpl(
    private val conversionProperties: ConversionProperties,
    private val timestampProvider: TimestampProvider,
    private val exchangeRatesProvider: ExchangeRatesProvider,
    private val convertableCurrenciesProvider: ConvertableCurrenciesProvider,
    private val cacheManager: ExchangeRatesCacheManager,
    private val statisticDao: StatisticDAO,
    private val convertableCurrenciesCacheManager: ConvertableCurrenciesCacheManager
) : ExchangeRatesSyncService {

    @Async
    @Scheduled(cron = "\${jobs.exchangeRatesSyncService.current-year-refresh.cron}", zone = "UTC")
    fun refreshCurrentYear() {
        refreshCurrenciesCache()
        refreshRatesCache(
            LocalDate.of(timestampProvider.today(RATES_ZONE).year, 1, 1),
            LocalDate.of(timestampProvider.today(RATES_ZONE).year, 12, 31)
        )
    }

    @Async
    @Scheduled(cron = "\${jobs.exchangeRatesSyncService.today-refresh.cron}")
    fun refreshToday() {
        val cachedCurrencies = cacheManager.cache().asMap().keys.map { it.currency }.toSet()
        if (cachedCurrencies.isEmpty()) return
        val today = timestampProvider.today(RATES_ZONE)
        try {
            val ms = measureTimeMillis {
                val exchangeRates = exchangeRatesProvider.getExchangeRates(
                    conversionProperties.baseCurrency,
                    cachedCurrencies,
                    today,
                    today
                )

                exchangeRates.rates
                    .groupBy { HistoricalRateKey(it.currency, it.date.year) }
                    .mapValues { (_, v) -> v.sortedBy { it.date } }
                    .forEach { (k, v) -> cacheManager.merge(k, v) }
            }
            log.info { "Today's exchange rates cache successfully refreshed in ${ms}ms for currencies=$cachedCurrencies, date=$today" }
        } catch (e: FrankfurterUnavailableException) {
            log.warn(e) { "Today's exchange rates not refreshed; the cached rates stay as they were" }
        }
    }

    @Async
    @EventListener(ApplicationStartedEvent::class)
    fun loadHistoricalCache() {
        refreshCurrenciesCache()
        if (conversionProperties.history.startupPreload) {
            refreshRatesCache(conversionProperties.history.beginDate, timestampProvider.today(RATES_ZONE))
        }
    }

    private fun refreshCurrenciesCache() {
        try {
            val currencies = convertableCurrenciesProvider.getConvertableCurrencies()
                .associateBy { it.code }
            convertableCurrenciesCacheManager.replace(currencies)
        } catch (e: FrankfurterUnavailableException) {
            log.warn(e) { "Convertable currencies not refreshed; the cached list stays as it was" }
        }
    }

    private fun refreshRatesCache(from: LocalDate, to: LocalDate) {
        val currencies = convertableCurrenciesCacheManager.convertable(
            statisticDao.getUsedCurrencies() - conversionProperties.baseCurrency
        )
        if (currencies.isEmpty()) {
            log.info { "No convertable currency in use; exchange rates not refreshed" }
            return
        }
        try {
            val ms = measureTimeMillis {
                val exchangeRates = exchangeRatesProvider.getExchangeRates(
                    conversionProperties.baseCurrency,
                    currencies,
                    from,
                    to
                )
                val newValues = exchangeRates.rates
                    .groupBy { HistoricalRateKey(it.currency, it.date.year) }
                    .mapValues { (_, v) -> HistoricalRates.of(v.sortedBy { it.date }) }
                cacheManager.replace(newValues)
            }
            log.info { "Exchange rates cache successfully refreshed in ${ms}ms for currencies=$currencies, from=$from, to=$to" }
        } catch (e: FrankfurterUnavailableException) {
            log.warn(e) { "Exchange rates from $from to $to not refreshed; the cached rates stay as they were" }
        }
    }

    private companion object {
        private val log = KotlinLogging.logger {}
    }
}

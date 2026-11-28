package com.github.melancholic.fintrace.core.config

import com.github.benmanes.caffeine.cache.Cache
import com.github.benmanes.caffeine.cache.Caffeine
import com.github.benmanes.caffeine.cache.LoadingCache
import com.github.melancholic.fintrace.core.service.conversion.ConvertableCurrency
import com.github.melancholic.fintrace.core.service.conversion.ExchangeRatesCacheLoader
import com.github.melancholic.fintrace.core.service.conversion.HistoricalRateKey
import com.github.melancholic.fintrace.core.service.conversion.HistoricalRates
import org.springframework.cache.annotation.EnableCaching
import org.springframework.cache.caffeine.CaffeineCacheManager
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.util.concurrent.TimeUnit

@Configuration
@EnableCaching
class CacheConfiguration {

    @Bean
    fun userIdBySubCache() = Caffeine.newBuilder()
        .recordStats()
        .expireAfterWrite(55, TimeUnit.MINUTES)

    @Bean
    fun convertableCurrenciesCache(): Cache<String, ConvertableCurrency> =
        Caffeine.newBuilder()
            .recordStats()
            .build()

    @Bean
    fun historicalExchangeRatesCache(loader: ExchangeRatesCacheLoader):
            LoadingCache<HistoricalRateKey, HistoricalRates> =
        Caffeine.newBuilder()
            .recordStats()
            .build(loader)

    @Bean
    fun cacheManager(
        historicalExchangeRatesCache: LoadingCache<HistoricalRateKey, HistoricalRates>,
        convertableCurrenciesCache: Cache<String, ConvertableCurrency>,
    ) = CaffeineCacheManager().apply {
        registerCustomCache(USERID_BY_SUB_CACHE, userIdBySubCache().build())
        registerCustomCache(HISTORICAL_EXCHANGE_RATES_CACHE, historicalExchangeRatesCache as Cache<Any, Any>)
        registerCustomCache(CONVERTABLE_CURRENCIES_CACHE, convertableCurrenciesCache as Cache<Any, Any>)
    }

    companion object {
        const val USERID_BY_SUB_CACHE = "userIdBySubCache"
        const val HISTORICAL_EXCHANGE_RATES_CACHE = "historicalExchangeRatesCache"
        const val CONVERTABLE_CURRENCIES_CACHE = "convertableCurrenciesCache"
    }

}
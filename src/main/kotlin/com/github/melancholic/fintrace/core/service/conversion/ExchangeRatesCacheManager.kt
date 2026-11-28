package com.github.melancholic.fintrace.core.service.conversion

import com.github.benmanes.caffeine.cache.LoadingCache
import org.springframework.stereotype.Component

sealed interface ExchangeRatesCacheManager {
    fun cache(): LoadingCache<HistoricalRateKey, HistoricalRates>
    fun replace(newValues: Map<HistoricalRateKey, HistoricalRates>)
    fun merge(key: HistoricalRateKey, newValues: List<ExchangeRate>)
}

@Component
class ExchangeRatesCacheManagerImpl(
    private val historicalCache: LoadingCache<HistoricalRateKey, HistoricalRates>
) : ExchangeRatesCacheManager {

    override fun cache(): LoadingCache<HistoricalRateKey, HistoricalRates> = historicalCache

    override fun replace(newValues: Map<HistoricalRateKey, HistoricalRates>) = cache().putAll(newValues)
    override fun merge(
        key: HistoricalRateKey,
        newValues: List<ExchangeRate>
    ) {
        require(newValues.all { it.currency == key.currency }) { "Rates of another currency merged into $key" }
        cache().asMap().computeIfPresent(key) { _, v -> v.mergedWith(newValues) }
    }

}
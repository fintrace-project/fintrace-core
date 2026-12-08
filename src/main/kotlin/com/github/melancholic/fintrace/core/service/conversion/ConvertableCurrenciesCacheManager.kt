package com.github.melancholic.fintrace.core.service.conversion

import com.github.benmanes.caffeine.cache.Cache
import org.springframework.stereotype.Component

sealed interface ConvertableCurrenciesCacheManager {
    fun cache(): Cache<String, ConvertableCurrency>
    fun replace(newValues: Map<String, ConvertableCurrency>)
    fun convertable(currencies: Set<String>): Set<String>
}

@Component
class ConvertableCurrenciesCacheManagerImpl(
    private val cache: Cache<String, ConvertableCurrency>
) : ConvertableCurrenciesCacheManager {

    override fun cache() = cache
    override fun replace(newValues: Map<String, ConvertableCurrency>) {
        cache().putAll(newValues)
        cache().asMap().keys.retainAll(newValues.keys)
    }

    override fun convertable(currencies: Set<String>): Set<String> {
        val known = cache().asMap().keys
        return if (known.isEmpty()) currencies else currencies.filter { it in known }.toSet()
    }
}

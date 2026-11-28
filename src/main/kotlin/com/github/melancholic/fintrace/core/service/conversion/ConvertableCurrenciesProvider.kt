package com.github.melancholic.fintrace.core.service.conversion

interface ConvertableCurrenciesProvider {
    fun getConvertableCurrencies(): Set<ConvertableCurrency>
}


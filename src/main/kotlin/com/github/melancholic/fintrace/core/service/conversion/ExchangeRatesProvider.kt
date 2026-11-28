package com.github.melancholic.fintrace.core.service.conversion

import java.time.LocalDate

interface ExchangeRatesProvider {
    fun getExchangeRates(baseCurrency: String, currencies: Set<String>, from: LocalDate, to: LocalDate): ExchangeRates
    fun getExchangeRatesAsOfDate(baseCurrency: String, currencies: Set<String>, at: LocalDate): ExchangeRates
}


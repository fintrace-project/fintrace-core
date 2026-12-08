package com.github.melancholic.fintrace.core.service.conversion

import java.time.LocalDate

interface ExchangeRatesProvider {
    /** Rates dated within [from, to] only. */
    fun getExchangeRates(
        baseCurrency: String,
        currencies: Set<String>,
        from: LocalDate,
        to: LocalDate
    ): ExchangeRates
}

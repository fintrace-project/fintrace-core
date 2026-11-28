package com.github.melancholic.fintrace.core.service.conversion

import java.math.BigDecimal
import java.time.LocalDate

data class ExchangeRates(
    val baseCurrency: String,
    val from: LocalDate,
    val to: LocalDate,
    val rates: List<ExchangeRate>
)

data class ExchangeRate(
    val currency: String,
    val date: LocalDate,
    val rate: BigDecimal
)

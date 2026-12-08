package com.github.melancholic.fintrace.core.integration.frankfurter

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import java.math.BigDecimal
import java.time.LocalDate

@JsonIgnoreProperties(ignoreUnknown = true)
data class FrankfurterExchangeRateResponse(
    val date: LocalDate,
    val base: String,
    val quote: String,
    val rate: BigDecimal,
)

package com.github.melancholic.fintrace.core.integration.frankfurter

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import java.time.LocalDate

@JsonIgnoreProperties(ignoreUnknown = true)
data class FrankfurterCurrencyResponse(
    @JsonProperty("iso_code") val isoCode: String,
    val name: String,
    @JsonProperty("start_date") val startDate: LocalDate,
    @JsonProperty("end_date") val endDate: LocalDate,
)

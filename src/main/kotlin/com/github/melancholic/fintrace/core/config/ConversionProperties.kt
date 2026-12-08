package com.github.melancholic.fintrace.core.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration
import java.time.LocalDate
import java.time.Period

@ConfigurationProperties(prefix = "fintrace.core.currency-conversion")
data class ConversionProperties(
    val baseCurrency: String = "EUR",
    val lookupRateInterval: Period = Period.ofDays(14),
    val retryAfter: Duration = Duration.ofMinutes(1),
    val history: ConversionHistoryProperties,
) {

    data class ConversionHistoryProperties(
        val startupPreload: Boolean,
        val beginDate: LocalDate,
    )
}

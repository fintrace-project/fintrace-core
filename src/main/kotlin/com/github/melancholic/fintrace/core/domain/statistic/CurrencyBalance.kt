package com.github.melancholic.fintrace.core.domain.statistic

import java.math.BigDecimal

data class CurrencyBalance(
    val currency: String,
    val total: BigDecimal,
    val startTotal: BigDecimal?
)

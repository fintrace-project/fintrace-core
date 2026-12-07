package com.github.melancholic.fintrace.core.domain.statistic

import java.math.BigDecimal
import java.time.LocalDate

typealias Converter = (amount: CurrencyAmount, date: LocalDate) -> ConvertibleAmount

data class CurrencyAmounts(
    val byCurrency: List<CurrencyAmount>,
    val converted: ConvertedAmount? = null
) {
    companion object {
        val EMPTY = CurrencyAmounts(emptyList())
    }
}

data class CurrencyAmount(
    val currency: String,
    val total: BigDecimal,
    val change: BigDecimal? = null,
    val changeRatio: BigDecimal? = null,
    val ratio: BigDecimal? = null
)

data class ConvertedAmount(
    val currency: String,
    val total: BigDecimal,
    val coveredCurrencies: List<String>,
    val ratesAsOf: LocalDate,
    val byCurrency: List<ConvertedCurrency>,
    val change: BigDecimal? = null,
    val changeRatio: BigDecimal? = null,
    val ratio: BigDecimal? = null
)

data class ConvertedCurrency(
    val currency: String,
    val rate: BigDecimal?,
    val total: BigDecimal,
    val share: BigDecimal?
)

data class ConvertibleAmount(
    val currency: String,
    val total: BigDecimal,
    val converted: BigDecimal?,
    val rateDate: LocalDate?
)

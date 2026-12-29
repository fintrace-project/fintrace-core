package com.github.melancholic.fintrace.core.api.v1.dto

import com.fasterxml.jackson.annotation.JsonInclude
import com.github.melancholic.fintrace.core.domain.entity.CategoryKind
import com.github.melancholic.fintrace.core.domain.statistic.Granularity
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.*

data class CurrencyAmountsResponse(
    val byCurrency: List<CurrencyAmountResponse>,
    val converted: ConvertedAmountResponse?,
)

data class CurrencyAmountResponse(
    val currency: String,
    val total: BigDecimal,
    @field:JsonInclude(JsonInclude.Include.NON_NULL)
    val change: BigDecimal? = null,
    @field:JsonInclude(JsonInclude.Include.NON_NULL)
    val changeRatio: BigDecimal? = null,
    @field:JsonInclude(JsonInclude.Include.NON_NULL)
    val ratio: BigDecimal? = null,
)

data class ConvertedAmountResponse(
    val currency: String,
    val total: BigDecimal,
    val coveredCurrencies: List<String>,
    val ratesAsOf: LocalDate,
    val byCurrency: List<ConvertedCurrencyResponse>,
    @field:JsonInclude(JsonInclude.Include.NON_NULL)
    val change: BigDecimal? = null,
    @field:JsonInclude(JsonInclude.Include.NON_NULL)
    val changeRatio: BigDecimal? = null,
    @field:JsonInclude(JsonInclude.Include.NON_NULL)
    val ratio: BigDecimal? = null,
)

data class ConvertedCurrencyResponse(
    val currency: String,
    val rate: BigDecimal?,
    val total: BigDecimal,
    val share: BigDecimal?,
)

data class BalancesByCurrenciesResponse(
    val asOf: LocalDate,
    val totals: CurrencyAmountsResponse,
)

data class BalancesSeriesResponse(
    val granularity: Granularity,
    val from: LocalDate,
    val to: LocalDate,
    val buckets: List<BalancesSeriesBucketResponse>,
    val totals: CurrencyAmountsResponse,
    val opening: CurrencyAmountsResponse,
)

data class BalancesSeriesBucketResponse(
    val start: LocalDate,
    val balance: CurrencyAmountsResponse,
)

data class CashflowResponse(
    val granularity: Granularity,
    val from: LocalDate,
    val to: LocalDate,
    val buckets: List<CashflowBucketResponse>,
    val totals: CashflowTotalsResponse,
)

data class CashflowBucketResponse(
    val start: LocalDate,
    val income: CurrencyAmountsResponse,
    val expense: CurrencyAmountsResponse,
    val net: CurrencyAmountsResponse,
    val count: List<CurrencyCountResponse>,
    val netRatio: List<CurrencyRatioResponse>,
    val convertedNetRatio: BigDecimal?,
)

data class CashflowTotalsResponse(
    val income: CurrencyAmountsResponse,
    val expense: CurrencyAmountsResponse,
    val expenseRatio: List<CurrencyRatioResponse>,
    val net: CurrencyAmountsResponse,
    val netRatio: List<CurrencyRatioResponse>,
    val count: List<CurrencyCountResponse>,
    val convertedExpenseRatio: BigDecimal?,
    val convertedNetRatio: BigDecimal?,
    val perDay: CashflowPerDayResponse,
)

data class CashflowPerDayResponse(
    val income: CurrencyAmountsResponse,
    val expense: CurrencyAmountsResponse,
    val net: CurrencyAmountsResponse,
)

data class CurrencyCountResponse(
    val currency: String,
    val count: Long,
)

data class CurrencyRatioResponse(
    val currency: String,
    val ratio: BigDecimal,
)

data class CategoryTotalsResponse(
    val from: LocalDate,
    val to: LocalDate,
    val kind: CategoryKind,
    val rows: List<CategoryTotalResponse>,
)

data class CategoryTotalResponse(
    val categoryId: UUID,
    val parentId: UUID?,
    val total: CurrencyAmountsResponse,
    val selfTotal: CurrencyAmountsResponse,
)

data class TopCategoriesResponse(
    val from: LocalDate,
    val to: LocalDate,
    val kind: CategoryKind,
    val total: CurrencyAmountsResponse,
    val rows: List<TopCategoryResponse>,
    val other: CurrencyAmountsResponse,
)

data class TopCategoryResponse(
    val categoryId: UUID,
    val total: CurrencyAmountsResponse,
)

data class WeekdaysResponse(
    val from: LocalDate,
    val to: LocalDate,
    val weekdays: List<WeekdayResponse>,
    val perDay: CurrencyAmountsResponse,
    @field:JsonInclude(JsonInclude.Include.NON_NULL)
    val day: WeekdayDayResponse? = null,
)

data class WeekdayResponse(
    val weekday: DayOfWeek,
    val days: Int,
    val average: CurrencyAmountsResponse,
)

data class WeekdayDayResponse(
    val date: LocalDate,
    val weekday: DayOfWeek,
    val expense: CurrencyAmountsResponse,
)

package com.github.melancholic.fintrace.core.domain.statistic

import com.github.melancholic.fintrace.core.util.MathUtils.RATE_PRECISION
import com.github.melancholic.fintrace.core.util.MathUtils.roundToMinorUnits
import com.github.melancholic.fintrace.core.util.MathUtils.sharesOf
import java.math.BigDecimal
import java.time.LocalDate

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
    val total: BigDecimal
)

data class ConvertedAmount(
    val currency: String,
    val total: BigDecimal,
    val coveredCurrencies: List<String>,
    val ratesAsOf: LocalDate,
    val byCurrency: List<ConvertedCurrency>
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

private data class CoveredAmount(
    val currency: String,
    val total: BigDecimal,
    val converted: BigDecimal,
    val rateDate: LocalDate
)

internal fun List<ConvertibleAmount>.toConvertedAmount(targetCurrency: String): ConvertedAmount? {
    val covered = mapNotNull { amount ->
        amount.converted?.let { converted ->
            amount.rateDate?.let { CoveredAmount(amount.currency, amount.total, converted, it) }
        }
    }.sortedBy { it.currency }
    if (covered.isEmpty()) return null

    val rounded = covered.map { roundToMinorUnits(it.converted, targetCurrency) }
    val total = rounded.fold(BigDecimal.ZERO, BigDecimal::add)
    val shares = sharesOf(rounded, total)

    return ConvertedAmount(
        currency = targetCurrency,
        total = total,
        coveredCurrencies = covered.map { it.currency },
        ratesAsOf = covered.minOf { it.rateDate },
        byCurrency = covered.mapIndexed { i, it ->
            ConvertedCurrency(
                currency = it.currency,
                rate = it.total
                    .takeIf { t -> t.signum() != 0 }
                    ?.let { t -> it.converted.divide(t, RATE_PRECISION) },
                total = rounded[i],
                share = shares?.get(i)
            )
        }
    )
}

internal fun List<CurrencyAmounts>.sumByCurrency(): CurrencyAmounts {
    val sums = sortedMapOf<String, BigDecimal>()
    forEach { amounts ->
        amounts.byCurrency.forEach {
            sums.merge(it.currency, it.total, BigDecimal::add)
        }
    }
    return sums.toCurrencyAmounts()
}

internal fun <R> List<R>.amountsOf(currency: (R) -> String?, total: (R) -> BigDecimal?) = CurrencyAmounts(
    mapNotNull { row ->
        currency(row)?.let { c ->
            total(row)?.let { CurrencyAmount(c, it) }
        }
    }
)

internal fun Map<String, BigDecimal>.toCurrencyAmounts() =
    CurrencyAmounts(map { (currency, total) -> CurrencyAmount(currency, total) })

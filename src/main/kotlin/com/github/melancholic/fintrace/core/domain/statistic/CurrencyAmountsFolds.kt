package com.github.melancholic.fintrace.core.domain.statistic

import com.github.melancholic.fintrace.core.util.MathUtils.RATE_PRECISION
import com.github.melancholic.fintrace.core.util.MathUtils.changeRatioOf
import com.github.melancholic.fintrace.core.util.MathUtils.roundToMinorUnits
import com.github.melancholic.fintrace.core.util.MathUtils.sharesOf
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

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

private data class DatedAmount(
    val amount: CurrencyAmount,
    val date: LocalDate
)

internal fun <R> List<R>.convertedSums(
    currency: (R) -> String?,
    total: (R) -> BigDecimal?,
    dateOf: (R) -> LocalDate,
    convert: Converter
): List<ConvertibleAmount> = mapNotNull { row ->
    currency(row)?.let { c -> total(row)?.let { DatedAmount(CurrencyAmount(c, it), dateOf(row)) } }
}
    .groupBy { it.amount.currency }
    .map { (currency, days) -> days.sumConverted(currency, convert) }

private fun List<DatedAmount>.sumConverted(currency: String, convert: Converter): ConvertibleAmount {
    val total = sumOf { it.amount.total }
    val uncovered = ConvertibleAmount(currency, total, null, null)
    val converted = filter { it.amount.total.signum() != 0 }
        .ifEmpty { listOf(last()) }
        .map { convert(it.amount, it.date) }
    return ConvertibleAmount(
        currency = currency,
        total = total,
        converted = converted.sumOf { it.converted ?: return uncovered },
        rateDate = converted.minOf { it.rateDate ?: return uncovered }
    )
}

internal fun List<ConvertibleAmount>.toAmounts(targetCurrency: String) =
    CurrencyAmounts(map { CurrencyAmount(it.currency, it.total) }, toConvertedAmount(targetCurrency))

internal fun List<ConvertibleAmount>.convertedRatioTo(base: List<ConvertibleAmount>): BigDecimal? {
    if (leavesMoneyOut() || base.leavesMoneyOut()) return null
    return changeRatioOf(sumOf { it.converted ?: BigDecimal.ZERO }, base.sumOf { it.converted ?: BigDecimal.ZERO })
}

internal fun List<ConvertibleAmount>.withRatioTo(base: List<ConvertibleAmount>, targetCurrency: String): CurrencyAmounts {
    val baseOf = base.associateBy { it.currency }
    return CurrencyAmounts(
        byCurrency = map {
            CurrencyAmount(
                currency = it.currency,
                total = it.total.setScale(4, RoundingMode.HALF_EVEN),
                ratio = baseOf[it.currency]?.let { b -> changeRatioOf(it.total, b.total) }
            )
        },
        converted = toConvertedAmount(targetCurrency)?.copy(ratio = convertedRatioTo(base))
    )
}

private fun List<ConvertibleAmount>.leavesMoneyOut() = any { it.converted == null && it.total.signum() != 0 }

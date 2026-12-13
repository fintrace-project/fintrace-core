package com.github.melancholic.fintrace.core.domain.statistic

import com.github.melancholic.fintrace.core.util.MathUtils.changeRatioOf
import com.github.melancholic.fintrace.core.util.MathUtils.roundToMinorUnits
import java.math.BigDecimal
import java.time.LocalDate

internal fun List<CurrencyBalance>.toCurrencyAmounts(
    targetCurrency: String,
    asOf: LocalDate,
    since: LocalDate?,
    convert: Converter
): CurrencyAmounts {
    val byCurrency = map { it.toCurrencyAmount() }
    val atEnd = map { convert(CurrencyAmount(it.currency, it.total), asOf) }
    if (since == null) return CurrencyAmounts(byCurrency, atEnd.toConvertedAmount(targetCurrency))

    val atStart = map { it.startAt(since, convert) }
    val converted = atEnd.zip(atStart) { end, start -> end.coveredWith(start) }
        .toConvertedAmount(targetCurrency)
        ?: return CurrencyAmounts(byCurrency, null)

    val startTotal = atStart
        .filter { it.currency in converted.coveredCurrencies }
        .sumOf { roundToMinorUnits(it.converted!!, targetCurrency) }

    val change = converted.total - startTotal

    return CurrencyAmounts(
        byCurrency,
        converted.copy(change = change, changeRatio = changeRatioOf(change, startTotal))
    )
}

internal fun List<CurrencyBalance>.toBucketAmounts(
    targetCurrency: String,
    asOf: LocalDate,
    since: LocalDate,
    convert: Converter
): CurrencyAmounts {
    val byCurrency = map { it.toCurrencyAmount() }
    val converted = map { convert(CurrencyAmount(it.currency, it.total), asOf) }
        .toConvertedAmount(targetCurrency)
        ?: return CurrencyAmounts(byCurrency, null)

    val atStart = filter { it.currency in converted.coveredCurrencies }.map { it.startAt(since, convert) }
    if (atStart.any { it.converted == null }) return CurrencyAmounts(byCurrency, converted)

    val startTotal = atStart.sumOf { roundToMinorUnits(it.converted!!, targetCurrency) }
    val change = converted.total - startTotal
    val ratesAsOf = listOfNotNull(converted.ratesAsOf, atStart.mapNotNull { it.rateDate }.minOrNull()).min()
    return CurrencyAmounts(
        byCurrency,
        converted.copy(change = change, changeRatio = changeRatioOf(change, startTotal), ratesAsOf = ratesAsOf)
    )
}

private fun CurrencyBalance.toCurrencyAmount(): CurrencyAmount {
    val start = startTotal ?: return CurrencyAmount(currency, total)
    val change = total - start
    return CurrencyAmount(currency, total, change, changeRatioOf(change, start))
}

private fun CurrencyBalance.startAt(since: LocalDate, convert: Converter): ConvertibleAmount {
    val start = requireNotNull(startTotal) { "No start total for $currency although since=$since" }
    return if (start.signum() == 0) {
        ConvertibleAmount(currency, start, BigDecimal.ZERO, null)
    } else {
        convert(CurrencyAmount(currency, start), since)
    }
}

private fun ConvertibleAmount.coveredWith(start: ConvertibleAmount): ConvertibleAmount = when {
    converted == null || rateDate == null -> this
    start.converted == null -> copy(converted = null, rateDate = null)
    else -> copy(rateDate = listOfNotNull(rateDate, start.rateDate).min())
}

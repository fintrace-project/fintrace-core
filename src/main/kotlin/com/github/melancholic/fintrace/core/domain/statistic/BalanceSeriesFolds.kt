package com.github.melancholic.fintrace.core.domain.statistic

import com.github.melancholic.fintrace.core.domain.entity.BalanceSeriesRow
import java.math.BigDecimal
import java.time.LocalDate

data class SeriesOpening(
    val date: LocalDate,
    val rows: List<BalanceSeriesRow>
)

fun List<BalanceSeriesRow>.toSeriesBuckets(
    granularity: Granularity,
    to: LocalDate,
    opening: SeriesOpening,
    targetCurrency: String,
    convert: Converter
): List<BalancesSeriesBucket> = bucketEnds(granularity, to, opening).zipWithNext { previous, current ->
    BalancesSeriesBucket(
        start = current.start,
        balance = current.amountsSince(previous, targetCurrency, convert)
    )
}

fun List<BalanceSeriesRow>.toSeriesTotals(
    granularity: Granularity,
    to: LocalDate,
    opening: SeriesOpening,
    targetCurrency: String,
    convert: Converter
): CurrencyAmounts {
    val ends = bucketEnds(granularity, to, opening)
    return ends.last().amountsSince(ends.first(), targetCurrency, convert)
}

fun SeriesOpening.toAmounts(targetCurrency: String, convert: Converter): CurrencyAmounts = rows.convertedSums(
    currency = BalanceSeriesRow::currency,
    total = BalanceSeriesRow::total,
    dateOf = { date },
    convert = convert
).toAmounts(targetCurrency)

private class BucketEnd(
    val start: LocalDate,
    val date: LocalDate,
    val totals: Map<String, BigDecimal>
)

private fun List<BalanceSeriesRow>.bucketEnds(
    granularity: Granularity,
    to: LocalDate,
    opening: SeriesOpening
): List<BucketEnd> = listOf(BucketEnd(opening.date, opening.date, opening.rows.totals())) +
    groupBy { it.start }.map { (start, rows) ->
        BucketEnd(start, minOf(granularity.lastDate(start), to), rows.totals())
    }

private fun List<BalanceSeriesRow>.totals(): Map<String, BigDecimal> =
    mapNotNull { row -> row.currency?.let { c -> row.total?.let { c to it } } }.toMap()

private fun BucketEnd.amountsSince(
    start: BucketEnd,
    targetCurrency: String,
    convert: Converter
) = totals.map { (currency, total) -> CurrencyBalance(currency, total, start.totals[currency] ?: BigDecimal.ZERO) }
    .toCurrencyAmounts(targetCurrency, asOf = date, since = start.date, convert = convert)

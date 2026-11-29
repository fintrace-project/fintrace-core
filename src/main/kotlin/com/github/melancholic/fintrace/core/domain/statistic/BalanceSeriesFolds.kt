package com.github.melancholic.fintrace.core.domain.statistic

import com.github.melancholic.fintrace.core.domain.entity.BalanceSeriesRow
import java.time.LocalDate

fun List<BalanceSeriesRow>.toSeriesBuckets(
    granularity: Granularity,
    to: LocalDate,
    targetCurrency: String,
    convert: Converter
): List<BalancesSeriesBucket> =
    groupBy { it.start }.map { (start, rows) ->
        BalancesSeriesBucket(
            start = start,
            balance = rows.convertedSums(
                currency = BalanceSeriesRow::currency,
                total = BalanceSeriesRow::total,
                dateOf = { minOf(granularity.next(it.start).minusDays(1), to) },
                convert = convert
            ).toAmounts(targetCurrency),
        )
    }

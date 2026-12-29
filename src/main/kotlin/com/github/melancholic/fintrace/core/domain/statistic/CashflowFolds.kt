package com.github.melancholic.fintrace.core.domain.statistic

import com.github.melancholic.fintrace.core.domain.entity.CashflowRow
import com.github.melancholic.fintrace.core.util.MathUtils.divideWithDefaultPrecision
import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

// A bucket's rows are its days (D6): each converts at its own rate, then they are summed
fun List<CashflowRow>.toCashflowBuckets(
    granularity: Granularity,
    to: LocalDate,
    targetCurrency: String,
    convert: Converter
): List<CashflowBucket> = groupBy { it.start }.map { (start, days) ->
    val lastDay = minOf(granularity.lastDate(start), to)
    fun amounts(pick: (CashflowRow) -> BigDecimal) = days.sums(pick, lastDay, convert).toAmounts(targetCurrency)

    CashflowBucket(
        start = start,
        income = amounts(CashflowRow::income),
        expense = amounts(CashflowRow::expense),
        net = amounts(CashflowRow::net),
        count = days.counts(),
    )
}

fun List<CashflowRow>.toCashflowTotals(
    from: LocalDate,
    until: LocalDateTime,
    targetCurrency: String,
    convert: Converter
): CashflowTotals {
    val byCurrency = groupBy { it.currency }
        .mapNotNull { (currency, rows) -> currency?.let { it to rows } }

    fun ratio(part: (CashflowRow) -> BigDecimal, base: (CashflowRow) -> BigDecimal): List<CurrencyRatio> =
        byCurrency.mapNotNull { (currency, rows) ->
            val baseSum = rows.sumOf(base)
            if (baseSum.signum() == 0) {
                null
            } else {
                CurrencyRatio(currency, rows.sumOf(part).divideWithDefaultPrecision(baseSum))
            }
        }

    val days = BigDecimal.valueOf(ChronoUnit.DAYS.between(from, until.toLocalDate()))

    fun perDay(sums: List<ConvertibleAmount>) = CurrencyAmounts(
        sums.map { CurrencyAmount(it.currency, it.total.divideWithDefaultPrecision(days)) },
        sums.map {
            it.copy(
                total = it.total.divide(days, MathContext.DECIMAL128),
                converted = it.converted?.divide(days, MathContext.DECIMAL128)
            )
        }.toConvertedAmount(targetCurrency)
    )

    val lastDay = until.toLocalDate().minusDays(1)
    val income = sums(CashflowRow::income, lastDay, convert)
    val expense = sums(CashflowRow::expense, lastDay, convert)
    val net = sums(CashflowRow::net, lastDay, convert)

    return CashflowTotals(
        income = income.toAmounts(targetCurrency),
        expense = expense.toAmounts(targetCurrency),
        expenseRatio = ratio(part = CashflowRow::expense, base = CashflowRow::income),
        net = net.toAmounts(targetCurrency),
        count = counts(),
        netRatio = ratio(part = CashflowRow::net, base = CashflowRow::income),
        convertedExpenseRatio = expense.convertedRatioTo(income),
        convertedNetRatio = net.convertedRatioTo(income),
        perDay = CashflowPerDay(income = perDay(income), expense = perDay(expense), net = perDay(net)),
    )
}

private fun List<CashflowRow>.sums(
    pick: (CashflowRow) -> BigDecimal,
    lastDay: LocalDate,
    convert: Converter
) = convertedSums(CashflowRow::currency, pick, { it.day ?: lastDay }, convert)

private fun List<CashflowRow>.counts() = groupBy { it.currency }
    .mapNotNull { (currency, rows) ->
        currency
            ?.let { CurrencyCount(it, rows.sumOf { row -> row.operations }) }
    }

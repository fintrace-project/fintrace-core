package com.github.melancholic.fintrace.core.domain.statistic

import com.github.melancholic.fintrace.core.domain.entity.CashflowRow
import com.github.melancholic.fintrace.core.util.MathUtils.changeRatioOf
import com.github.melancholic.fintrace.core.util.MathUtils.divideAs128Decimal
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit

private data class SpendingDay(
    val day: LocalDate,
    val currency: String,
    val expense: BigDecimal
)

fun List<CashflowRow>.toWeekdays(
    from: LocalDate,
    to: LocalDate,
    day: LocalDate?,
    targetCurrency: String,
    converter: Converter
): Weekdays {
    val currencies = mapNotNull { it.currency }.toSet()

    val spending = mapNotNull { row ->
        val date = row.day ?: return@mapNotNull null
        val currency = row.currency ?: return@mapNotNull null
        SpendingDay(date, currency, row.expense)
            .takeIf { date in from..to }
    }

    fun sums(days: List<SpendingDay>, zeroAt: LocalDate): List<ConvertibleAmount> =
        (days + currencies.map { SpendingDay(zeroAt, it, BigDecimal.ZERO) })
            .convertedSums(
                SpendingDay::currency,
                SpendingDay::expense,
                SpendingDay::day,
                converter
            )
            .sortedBy { it.currency }

    val counts = weekdayCounts(from, to)

    val mean = sums(spending, to)
        .dividedBy(ChronoUnit.DAYS.between(from, to) + 1)

    val averages = DayOfWeek.entries.associateWith { weekday ->
        counts.getValue(weekday)
            .takeIf { it > 0 }
            ?.let { n ->
                sums(spending.filter { it.day.dayOfWeek == weekday }, to)
                    .dividedBy(n)
            }
    }

    return Weekdays(
        from = from,
        to = to,
        weekdays = DayOfWeek.entries.map { weekday ->
            WeekdayRow(
                weekday = weekday,
                days = counts.getValue(weekday).toInt(),
                average = averages[weekday]?.withRatioTo(mean, targetCurrency) ?: CurrencyAmounts.EMPTY
            )
        },
        perDay = mean.rounded(targetCurrency),
        day = day?.let { date ->
            val average = requireNotNull(averages[date.dayOfWeek]) { "day $date is outside $from to $to" }
            WeekdayDay(
                date = date,
                weekday = date.dayOfWeek,
                expense = sums(spending.filter { it.day == date }, date).withRatioTo(average, targetCurrency)
            )
        }
    )
}

private fun weekdayCounts(from: LocalDate, to: LocalDate): Map<DayOfWeek, Long> {
    val total = ChronoUnit.DAYS.between(from, to) + 1
    return DayOfWeek.entries.associateWith { weekday ->
        val offset = (weekday.value - from.dayOfWeek.value + 7) % 7
        total / 7 + if (offset < total % 7) 1 else 0
    }
}

private fun List<ConvertibleAmount>.rounded(targetCurrency: String) = CurrencyAmounts(
    byCurrency = map { CurrencyAmount(it.currency, it.total.setScale(4, RoundingMode.HALF_EVEN)) },
    converted = toConvertedAmount(targetCurrency)
)

private fun List<ConvertibleAmount>.withRatioTo(base: List<ConvertibleAmount>, targetCurrency: String): CurrencyAmounts {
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

private fun List<ConvertibleAmount>.convertedRatioTo(base: List<ConvertibleAmount>): BigDecimal? {
    if (covered() != base.covered()) return null
    return changeRatioOf(sumOf { it.converted ?: BigDecimal.ZERO }, base.sumOf { it.converted ?: BigDecimal.ZERO })
}

private fun List<ConvertibleAmount>.covered() = filter { it.converted != null && it.rateDate != null }
    .map { it.currency }
    .toSet()

private fun List<ConvertibleAmount>.dividedBy(days: Long): List<ConvertibleAmount> {
    val divisor = BigDecimal.valueOf(days)
    return map {
        it.copy(
            total = it.total.divideAs128Decimal(divisor),
            converted = it.converted?.divideAs128Decimal(divisor)
        )
    }
}

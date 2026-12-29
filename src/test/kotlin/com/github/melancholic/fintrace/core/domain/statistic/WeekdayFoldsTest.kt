package com.github.melancholic.fintrace.core.domain.statistic

import com.github.melancholic.fintrace.core.domain.entity.CashflowRow
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.DayOfWeek.*
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Spending by weekday (3.16): the cashflow's days folded into seven averages, no Spring, no database. */
class WeekdayFoldsTest {

    // 2026-11-02 is a Monday and 2026-11-29 a Sunday: four of every weekday
    private val from = LocalDate.parse("2026-11-02")
    private val to = LocalDate.parse("2026-11-29")

    @Test
    fun `answers seven rows, Monday first, each counting its days in the period`() {
        // Wednesday 2026-11-04 to Friday 2026-11-13: ten days, the first three weekdays twice
        val weekdays = listOf(spent("2026-11-05", "EUR", "1"))
            .toWeekdays(LocalDate.parse("2026-11-04"), LocalDate.parse("2026-11-13"), null, "EUR", noRates)

        assertEquals(DayOfWeek.entries, weekdays.weekdays.map { it.weekday })
        assertEquals(
            mapOf(MONDAY to 1, TUESDAY to 1, WEDNESDAY to 2, THURSDAY to 2, FRIDAY to 2, SATURDAY to 1, SUNDAY to 1),
            weekdays.weekdays.associate { it.weekday to it.days }
        )
    }

    @Test
    fun `a weekday's average divides by every such day, quiet ones included`() {
        val weekdays = listOf(spent("2026-11-02", "EUR", "40")).toWeekdays(from, to, null, "EUR", noRates)

        assertEquals(amount("EUR", "10"), weekdays.row(MONDAY).average.byCurrency.single().copy(ratio = null))
        assertEquals(amount("EUR", "0"), weekdays.row(TUESDAY).average.byCurrency.single().copy(ratio = null))
    }

    @Test
    fun `ratio is a weekday's average against the period's daily mean`() {
        // 40 over 28 days is the mean; Monday's 10 is seven times it
        val weekdays = listOf(spent("2026-11-02", "EUR", "40")).toWeekdays(from, to, null, "EUR", rates("EUR" to "1"))

        assertEquals(BigDecimal("7.0000"), weekdays.row(MONDAY).average.byCurrency.single().ratio)
        assertEquals(BigDecimal("0.0000"), weekdays.row(TUESDAY).average.byCurrency.single().ratio)
        assertEquals(BigDecimal("10.00"), weekdays.row(MONDAY).average.converted?.total)
        assertEquals(BigDecimal("7.0000"), weekdays.row(MONDAY).average.converted?.ratio)
    }

    @Test
    fun `perDay is the period's spending over all its days, quiet ones included`() {
        val weekdays = listOf(spent("2026-11-02", "EUR", "40")).toWeekdays(from, to, null, "EUR", rates("EUR" to "1"))

        assertEquals(listOf(amount("EUR", "1.4286")), weekdays.perDay.byCurrency)
        assertEquals(BigDecimal("1.43"), weekdays.perDay.converted?.total)
        assertNull(weekdays.perDay.converted?.ratio)
    }

    @Test
    fun `perDay divides by the period as asked, not by its whole year`() {
        // Wednesday 2026-11-04 to Friday 2026-11-13: ten days; the YEAR bucket also answers October
        val weekdays = listOf(spent("2026-10-26", "EUR", "1000"), spent("2026-11-05", "EUR", "25"))
            .toWeekdays(LocalDate.parse("2026-11-04"), LocalDate.parse("2026-11-13"), null, "EUR", noRates)

        assertEquals(listOf(amount("EUR", "2.5")), weekdays.perDay.byCurrency)
    }

    @Test
    fun `perDay is the base every weekday's ratio is measured against`() {
        // ten days: 30 on the one Monday, 20 on one of two Thursdays, a mean of 5
        val weekdays = listOf(spent("2026-11-09", "EUR", "30"), spent("2026-11-05", "EUR", "20"))
            .toWeekdays(LocalDate.parse("2026-11-04"), LocalDate.parse("2026-11-13"), null, "EUR", noRates)

        val perDay = weekdays.perDay.byCurrency.single().total
        listOf(MONDAY, THURSDAY, FRIDAY).forEach { weekday ->
            val average = weekdays.row(weekday).average.byCurrency.single()
            assertEquals(average.total, (perDay * average.ratio!!).setScale(4))
        }
    }

    @Test
    fun `perDay converts only the currencies with rates, every currency still listed`() {
        val weekdays = listOf(spent("2026-11-02", "EUR", "40"), spent("2026-11-02", "USD", "20"))
            .toWeekdays(from, to, null, "EUR", rates("EUR" to "1"))

        assertEquals(listOf(amount("EUR", "1.4286"), amount("USD", "0.7143")), weekdays.perDay.byCurrency)
        assertEquals(listOf("EUR"), weekdays.perDay.converted?.coveredCurrencies)
        assertEquals(BigDecimal("1.43"), weekdays.perDay.converted?.total)
    }

    @Test
    fun `a period with no spending answers zero averages and no ratio`() {
        val weekdays = listOf(quiet("EUR")).toWeekdays(from, to, null, "EUR", rates("EUR" to "1"))

        weekdays.weekdays.forEach {
            assertEquals(amount("EUR", "0"), it.average.byCurrency.single())
            assertNull(it.average.converted?.ratio)
        }
        assertEquals(listOf(amount("EUR", "0")), weekdays.perDay.byCurrency)
    }

    @Test
    fun `a currency known only from its quiet row still answers on every weekday`() {
        val weekdays = listOf(spent("2026-11-02", "EUR", "40"), quiet("USD"))
            .toWeekdays(from, to, null, "EUR", noRates)

        weekdays.weekdays.forEach { row ->
            assertEquals(listOf("EUR", "USD"), row.average.byCurrency.map { it.currency })
            assertEquals(BigDecimal("0.0000"), row.average.byCurrency.last().total)
        }
    }

    @Test
    fun `days outside the period are left out, their currency kept`() {
        // the YEAR bucket reads from 1 January, so the cashflow answers days before `from`
        val weekdays = listOf(spent("2026-10-26", "EUR", "1000"), spent("2026-11-02", "USD", "8"))
            .toWeekdays(from, to, null, "EUR", noRates)

        assertEquals(
            listOf(amount("EUR", "0"), amount("USD", "2")),
            weekdays.row(MONDAY).average.byCurrency.map { it.copy(ratio = null) }
        )
    }

    @Test
    fun `a selection with no account answers seven empty rows`() {
        val weekdays = listOf(
            CashflowRow(LocalDate.parse("2026-01-01"), null, null, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0)
        ).toWeekdays(from, to, null, "EUR", noRates)

        assertEquals(7, weekdays.weekdays.size)
        weekdays.weekdays.forEach {
            assertEquals(emptyList(), it.average.byCurrency)
            assertNull(it.average.converted)
        }
        assertEquals(CurrencyAmounts.EMPTY, weekdays.perDay)
    }

    @Test
    fun `spending in a currency with no rate leaves no converted ratio, only the total`() {
        val weekdays = listOf(spent("2026-11-02", "EUR", "40"), spent("2026-11-02", "USD", "20"))
            .toWeekdays(from, to, null, "EUR", rates("EUR" to "1"))

        val monday = weekdays.row(MONDAY).average
        assertEquals(listOf("EUR"), monday.converted?.coveredCurrencies)
        assertEquals(BigDecimal("10.00"), monday.converted?.total)
        assertNull(monday.converted?.ratio)
    }

    @Test
    fun `a currency with no rate and no spending leaves the converted ratio answered`() {
        val weekdays = listOf(spent("2026-11-02", "EUR", "40"), quiet("USD"))
            .toWeekdays(from, to, null, "EUR", rates("EUR" to "1"))

        assertEquals(BigDecimal("7.0000"), weekdays.row(MONDAY).average.converted?.ratio)
    }

    @Test
    fun `no converted ratio where the weekday and the mean cover different currencies`() {
        // USD's Tuesday has no rate: the mean leaves USD out, Monday's average does not
        val convert = rates("EUR" to "1", "USD" to "2", missing = setOf("USD" to "2026-11-03"))
        val weekdays = listOf(
            spent("2026-11-02", "USD", "4"),
            spent("2026-11-03", "USD", "4"),
            spent("2026-11-04", "EUR", "28"),
        ).toWeekdays(from, to, null, "EUR", convert)

        val monday = weekdays.row(MONDAY).average
        assertEquals(listOf("EUR", "USD"), monday.converted?.coveredCurrencies)
        assertNull(monday.converted?.ratio)
        assertEquals(BigDecimal("3.5000"), monday.byCurrency.last().ratio)
    }

    @Test
    fun `no day is answered unless one is asked for`() {
        assertNull(listOf(spent("2026-11-02", "EUR", "40")).toWeekdays(from, to, null, "EUR", noRates).day)
    }

    @Test
    fun `a day answers its spending against its weekday's average`() {
        // Mondays: 40 and 20 over four, an average of 15
        val rows = listOf(spent("2026-11-02", "EUR", "40"), spent("2026-11-09", "EUR", "20"))

        val day = rows.toWeekdays(from, to, LocalDate.parse("2026-11-09"), "EUR", rates("EUR" to "1")).day!!

        assertEquals(LocalDate.parse("2026-11-09"), day.date)
        assertEquals(MONDAY, day.weekday)
        assertEquals(BigDecimal("20.0000"), day.expense.byCurrency.single().total)
        assertEquals(BigDecimal("1.3333"), day.expense.byCurrency.single().ratio)
        assertEquals(BigDecimal("1.3333"), day.expense.converted?.ratio)
    }

    @Test
    fun `a quiet day answers zero against its weekday's average`() {
        val rows = listOf(spent("2026-11-02", "EUR", "40"))

        val day = rows.toWeekdays(from, to, LocalDate.parse("2026-11-16"), "EUR", noRates).day!!

        assertEquals(BigDecimal("0.0000"), day.expense.byCurrency.single().total)
        assertEquals(BigDecimal("0.0000"), day.expense.byCurrency.single().ratio)
    }

    private fun Weekdays.row(weekday: DayOfWeek) = weekdays.single { it.weekday == weekday }

    private val noRates: Converter = { amount, _ -> ConvertibleAmount(amount.currency, amount.total, null, null) }

    private fun rates(vararg rates: Pair<String, String>, missing: Set<Pair<String, String>> = emptySet()): Converter {
        val byCurrency = rates.associate { (currency, rate) -> currency to BigDecimal(rate) }
        val gaps = missing.map { (currency, date) -> currency to LocalDate.parse(date) }.toSet()
        return { amount, date ->
            val rate = byCurrency[amount.currency]?.takeIf { (amount.currency to date) !in gaps }
            ConvertibleAmount(amount.currency, amount.total, rate?.let { amount.total * it }, rate?.let { date })
        }
    }

    private fun spent(
        day: String,
        currency: String,
        expense: String
    ) = CashflowRow(
        LocalDate.parse(day).withDayOfYear(1),
        LocalDate.parse(day),
        currency,
        BigDecimal.ZERO.setScale(4),
        BigDecimal(expense).setScale(4),
        BigDecimal(expense).negate().setScale(4),
        1,
    )

    private fun quiet(currency: String) = CashflowRow(
        LocalDate.parse("2026-01-01"),
        null,
        currency,
        BigDecimal.ZERO.setScale(4),
        BigDecimal.ZERO.setScale(4),
        BigDecimal.ZERO.setScale(4),
        0,
    )

    private fun amount(currency: String, total: String) = CurrencyAmount(currency, BigDecimal(total).setScale(4))
}

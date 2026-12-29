package com.github.melancholic.fintrace.core.domain.statistic

import com.github.melancholic.fintrace.core.domain.entity.CashflowRow
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Cashflow's rows into buckets and the period's totals (3.6, 3.6b): no Spring, no database. */
class CashflowFoldsTest {

    @Test
    fun `a period's rows make one bucket holding every currency`() {
        val buckets = listOf(
            row("2026-03-01", "EUR", income = "0", expense = "12", net = "-12", operations = 1),
            row("2026-03-01", "USD", income = "5", expense = "0", net = "5", operations = 1),
        ).toCashflowBuckets()

        assertEquals(1, buckets.size)
        val march = buckets.single()
        assertEquals(LocalDate.parse("2026-03-01"), march.start)
        assertEquals(listOf(amount("EUR", "0"), amount("USD", "5")), march.income.byCurrency)
        assertEquals(listOf(amount("EUR", "12"), amount("USD", "0")), march.expense.byCurrency)
        assertEquals(listOf(amount("EUR", "-12"), amount("USD", "5")), march.net.byCurrency)
        assertEquals(listOf(CurrencyCount("EUR", 1), CurrencyCount("USD", 1)), march.count)
    }

    @Test
    fun `buckets keep the rows' order of dates`() {
        val starts = listOf(
            row("2026-01-01", "EUR"),
            row("2026-02-01", "EUR"),
            row("2026-03-01", "EUR"),
        ).toCashflowBuckets().map { it.start.toString() }

        assertEquals(listOf("2026-01-01", "2026-02-01", "2026-03-01"), starts)
    }

    @Test
    fun `a period with no account in the selection is kept, empty`() {
        val buckets = listOf(
            CashflowRow(LocalDate.parse("2026-01-01"), null, null, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0),
            CashflowRow(LocalDate.parse("2026-02-01"), null, null, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0),
        ).toCashflowBuckets()

        // D3: every bucket is present; it has nothing to show, not nothing to be
        assertEquals(2, buckets.size)
        buckets.forEach {
            assertEquals(emptyList(), it.income.byCurrency)
            assertEquals(emptyList(), it.expense.byCurrency)
            assertEquals(emptyList(), it.net.byCurrency)
            assertEquals(emptyList(), it.count)
        }
    }

    @Test
    fun `totals sum each currency over the buckets, in Core's order`() {
        val rows = listOf(
            row("2026-01-01", "EUR", income = "100", expense = "30.5", net = "69.5", operations = 2),
            row("2026-01-01", "USD", income = "0", expense = "0", net = "0", operations = 0),
            row("2026-02-01", "EUR", income = "0", expense = "12", net = "-12", operations = 1),
            row("2026-02-01", "USD", income = "5", expense = "0", net = "5", operations = 1),
        )

        val totals = rows.toCashflowTotals(february().firstStart, until("2026-03-01"))

        assertEquals(listOf(amount("EUR", "100"), amount("USD", "5")), totals.income.byCurrency)
        assertEquals(listOf(amount("EUR", "42.5"), amount("USD", "0")), totals.expense.byCurrency)
        assertEquals(listOf(amount("EUR", "57.5"), amount("USD", "5")), totals.net.byCurrency)
        assertEquals(listOf(CurrencyCount("EUR", 3), CurrencyCount("USD", 1)), totals.count)
    }

    @Test
    fun `per day divides each total by the period's days, at four places, half even`() {
        // January's 31 days, the whole of it asked for
        val totals = listOf(row("2026-01-01", "EUR", income = "100", expense = "31", net = "69", operations = 3))
            .toCashflowTotals(january().firstStart, until("2026-02-01"))

        assertEquals(listOf(amount("EUR", "3.2258")), totals.perDay.income.byCurrency)
        assertEquals(listOf(amount("EUR", "1.0000")), totals.perDay.expense.byCurrency)
        assertEquals(listOf(amount("EUR", "2.2258")), totals.perDay.net.byCurrency)
    }

    @Test
    fun `per day counts the days up to the requested to, not the bucket's end`() {
        // Half of January asked for: 15 days, so 30 a day rather than 30 over the month's 31
        val totals = listOf(row("2026-01-01", "EUR", income = "450", expense = "0", net = "450", operations = 1))
            .toCashflowTotals(january().firstStart, until("2026-01-16"))

        assertEquals(listOf(amount("EUR", "30.0000")), totals.perDay.income.byCurrency)
    }

    @Test
    fun `ratios divide the period's totals, one per currency, not each bucket's`() {
        val totals = listOf(
            row("2026-01-01", "EUR", income = "100", expense = "30", net = "70", operations = 2),
            row("2026-02-01", "EUR", income = "0", expense = "12", net = "-12", operations = 1),
        ).toCashflowTotals(february().firstStart, until("2026-03-01"))

        assertEquals(listOf(ratio("EUR", "0.4200")), totals.expenseRatio)
        assertEquals(listOf(ratio("EUR", "0.5800")), totals.netRatio)
    }

    @Test
    fun `a currency with no income is left out of both ratios, the rest in Core's order`() {
        val totals = listOf(
            row("2026-01-01", "EUR", income = "100", expense = "25", net = "75", operations = 2),
            row("2026-01-01", "GBP", income = "0", expense = "10", net = "-10", operations = 1),
            row("2026-01-01", "USD", income = "50", expense = "10", net = "40", operations = 2),
        ).toCashflowTotals(january().firstStart, until("2026-02-01"))

        assertEquals(listOf(ratio("EUR", "0.2500"), ratio("USD", "0.2000")), totals.expenseRatio)
        assertEquals(listOf(ratio("EUR", "0.7500"), ratio("USD", "0.8000")), totals.netRatio)
    }

    @Test
    fun `spending past the income answers an expense ratio above one and a negative net ratio`() {
        val totals = listOf(row("2026-01-01", "EUR", income = "10", expense = "35", net = "-25", operations = 2))
            .toCashflowTotals(january().firstStart, until("2026-02-01"))

        assertEquals(listOf(ratio("EUR", "3.5000")), totals.expenseRatio)
        assertEquals(listOf(ratio("EUR", "-2.5000")), totals.netRatio)
    }

    @Test
    fun `ratios round at four places, half even`() {
        // 1 / 20000 = 0.00005 exactly: half-up would answer 0.0001
        val totals = listOf(row("2026-01-01", "EUR", income = "20000", expense = "1", net = "19999", operations = 2))
            .toCashflowTotals(january().firstStart, until("2026-02-01"))

        assertEquals(listOf(ratio("EUR", "0.0000")), totals.expenseRatio)
        assertEquals(listOf(ratio("EUR", "1.0000")), totals.netRatio)
    }

    @Test
    fun `an empty selection totals nothing`() {
        val totals = listOf(
            CashflowRow(LocalDate.parse("2026-01-01"), null, null, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0),
        ).toCashflowTotals(january().firstStart, until("2026-02-01"))

        assertEquals(emptyList(), totals.income.byCurrency)
        assertEquals(emptyList(), totals.count)
        assertEquals(emptyList(), totals.perDay.net.byCurrency)
        assertEquals(emptyList(), totals.expenseRatio)
        assertEquals(emptyList(), totals.netRatio)
    }

    @Test
    fun `each day converts at its own rate before the bucket sums them`() {
        val rates = ratesOn("2026-01-10" to "2", "2026-01-20" to "3")
        val january = listOf(
            row("2026-01-01", "USD", income = "10", net = "10", operations = 1, day = "2026-01-10"),
            row("2026-01-01", "USD", income = "10", net = "10", operations = 1, day = "2026-01-20"),
        ).toCashflowBuckets(Granularity.MONTH, LocalDate.parse("2026-01-31"), "EUR", rates).single()

        // 10 × 2 + 10 × 3, not 20 at either day's rate
        assertEquals(listOf(amount("USD", "20")), january.income.byCurrency)
        val income = january.income.converted!!
        assertEquals(BigDecimal("50.00"), income.total)
        assertEquals(BigDecimal("2.5"), income.byCurrency.single().rate)
        assertEquals(LocalDate.parse("2026-01-10"), income.ratesAsOf)
        assertEquals(listOf(CurrencyCount("USD", 2)), january.count)
    }

    @Test
    fun `a day without a rate leaves its currency uncovered in that bucket`() {
        val rates = ratesOn("2026-01-10" to "2", "2026-02-10" to "2")
        val buckets = listOf(
            row("2026-01-01", "USD", income = "10", net = "10", operations = 1, day = "2026-01-10"),
            row("2026-01-01", "USD", income = "10", net = "10", operations = 1, day = "2026-01-20"),
            row("2026-02-01", "USD", income = "10", net = "10", operations = 1, day = "2026-02-10"),
        ).toCashflowBuckets(Granularity.MONTH, LocalDate.parse("2026-02-28"), "EUR", rates)

        // January is not undercounted at 10 × 2; February, every day rated, still converts
        assertNull(buckets[0].income.converted)
        assertEquals(BigDecimal("20.00"), buckets[1].income.converted!!.total)
    }

    @Test
    fun `a day with nothing on it needs no rate`() {
        // The 20th has no rate, but income is zero that day: only the expense figure needs it
        val rates = ratesOn("2026-01-10" to "2", "2026-01-31" to "2")
        val january = listOf(
            row("2026-01-01", "USD", income = "10", net = "10", operations = 1, day = "2026-01-10"),
            row("2026-01-01", "USD", expense = "5", net = "-5", operations = 1, day = "2026-01-20"),
            row("2026-01-01", "GBP", day = null),
        ).toCashflowBuckets(Granularity.MONTH, LocalDate.parse("2026-01-31"), "EUR", rates).single()

        val income = january.income.converted!!
        assertEquals(BigDecimal("20.00"), income.total)
        assertEquals(listOf("GBP"), january.expense.converted!!.coveredCurrencies)
        // A quiet currency converts its zero at the bucket's last day, so it is still covered
        assertEquals(listOf("GBP", "USD"), income.coveredCurrencies)
    }

    @Test
    fun `the last bucket's quiet currency converts at to, not at the month's end`() {
        val rates = ratesOn("2026-01-15" to "2")
        val january = listOf(row("2026-01-01", "USD", day = null))
            .toCashflowBuckets(Granularity.MONTH, LocalDate.parse("2026-01-15"), "EUR", rates).single()

        assertEquals(LocalDate.parse("2026-01-15"), january.income.converted!!.ratesAsOf)
    }

    @Test
    fun `totals and perDay carry converted, rounded once after the days are summed`() {
        val rates = ratesOn("2026-01-10" to "1.005", "2026-01-20" to "1.005")
        val totals = listOf(
            row("2026-01-01", "USD", income = "1", net = "1", operations = 1, day = "2026-01-10"),
            row("2026-01-01", "USD", income = "1", net = "1", operations = 1, day = "2026-01-20"),
        ).toCashflowTotals(january().firstStart, until("2026-02-01"), "EUR", rates)

        // 1.005 + 1.005 = 2.01; rounding each day first would give 1.00 + 1.00
        assertEquals(BigDecimal("2.01"), totals.income.converted!!.total)
        assertEquals(BigDecimal("2.01"), totals.net.converted!!.total)
        // 2.01 over January's 31 days
        assertEquals(BigDecimal("0.06"), totals.perDay.income.converted!!.total)
    }

    @Test
    fun `a missing rate anywhere in the period leaves the totals' currency uncovered`() {
        val rates = ratesOn("2026-01-10" to "2")
        val totals = listOf(
            row("2026-01-01", "USD", income = "10", net = "10", operations = 1, day = "2026-01-10"),
            row("2026-02-01", "USD", income = "10", net = "10", operations = 1, day = "2026-02-10"),
        ).toCashflowTotals(february().firstStart, until("2026-03-01"), "EUR", rates)

        assertNull(totals.income.converted)
        assertNull(totals.perDay.income.converted)
    }

    @Test
    fun `converted ratios divide the converted totals, every currency at its own rate`() {
        val rates = ratesOn("2026-01-10" to "2", "2026-01-20" to "3")
        val totals = listOf(
            row("2026-01-01", "USD", income = "100", net = "100", operations = 1, day = "2026-01-10"),
            row("2026-01-01", "GBP", income = "100", expense = "50", net = "50", operations = 2, day = "2026-01-20"),
        ).toCashflowTotals(january().firstStart, until("2026-02-01"), "EUR", rates)

        assertEquals(BigDecimal("0.3000"), totals.convertedExpenseRatio)
        assertEquals(BigDecimal("0.7000"), totals.convertedNetRatio)
    }

    @Test
    fun `with one currency at one rate the converted ratios equal its own`() {
        val totals = listOf(
            row("2026-01-01", "USD", income = "90", expense = "30", net = "60", operations = 2, day = "2026-01-10"),
        ).toCashflowTotals(january().firstStart, until("2026-02-01"), "EUR", ratesOn("2026-01-10" to "1.17"))

        assertEquals(totals.expenseRatio.single().ratio, totals.convertedExpenseRatio)
        assertEquals(totals.netRatio.single().ratio, totals.convertedNetRatio)
    }

    @Test
    fun `converted ratios divide the unrounded sums`() {
        val totals = listOf(
            row("2026-01-01", "USD", income = "0.03", expense = "0.01", net = "0.02", operations = 2, day = "2026-01-10"),
        ).toCashflowTotals(january().firstStart, until("2026-02-01"), "EUR", ratesOn("2026-01-10" to "0.5"))

        assertEquals(BigDecimal("0.3333"), totals.convertedExpenseRatio)
        assertEquals(BigDecimal("0.6667"), totals.convertedNetRatio)
    }

    @Test
    fun `converted spending past the income answers an expense ratio above one and a negative net ratio`() {
        val totals = listOf(
            row("2026-01-01", "USD", income = "10", expense = "35", net = "-25", operations = 2, day = "2026-01-10"),
        ).toCashflowTotals(january().firstStart, until("2026-02-01"), "EUR", ratesOn("2026-01-10" to "2"))

        assertEquals(BigDecimal("3.5000"), totals.convertedExpenseRatio)
        assertEquals(BigDecimal("-2.5000"), totals.convertedNetRatio)
    }

    @Test
    fun `without income there are no converted ratios`() {
        val totals = listOf(
            row("2026-01-01", "USD", expense = "10", net = "-10", operations = 1, day = "2026-01-10"),
        ).toCashflowTotals(january().firstStart, until("2026-02-01"), "EUR", ratesOn("2026-01-10" to "2"))

        assertEquals(BigDecimal("20.00"), totals.expense.converted!!.total)
        assertNull(totals.convertedExpenseRatio)
        assertNull(totals.convertedNetRatio)
    }

    @Test
    fun `a spending day without a rate leaves no converted ratios, only the currency's own`() {
        val totals = listOf(
            row("2026-01-01", "USD", income = "100", net = "100", operations = 1, day = "2026-01-10"),
            row("2026-01-01", "USD", expense = "40", net = "-40", operations = 1, day = "2026-01-20"),
        ).toCashflowTotals(january().firstStart, until("2026-02-01"), "EUR", ratesOn("2026-01-10" to "2"))

        assertEquals(BigDecimal("200.00"), totals.income.converted!!.total)
        assertNull(totals.convertedExpenseRatio)
        assertNull(totals.convertedNetRatio)
        assertEquals(listOf(ratio("USD", "0.4000")), totals.expenseRatio)
        assertEquals(listOf(ratio("USD", "0.6000")), totals.netRatio)
    }

    @Test
    fun `spending in a currency without any rate leaves no converted ratios`() {
        val rows = listOf(
            row("2026-01-01", "EUR", income = "100", net = "100", operations = 1, day = "2026-01-10"),
            row("2026-01-01", "USD", expense = "40", net = "-40", operations = 1, day = "2026-01-20"),
        )
        val rates = ratesOn("2026-01-10" to "1")

        val totals = rows.toCashflowTotals(january().firstStart, until("2026-02-01"), "EUR", rates)
        val bucket = rows.toCashflowBuckets(Granularity.MONTH, LocalDate.parse("2026-01-31"), "EUR", rates).single()

        assertNull(totals.convertedExpenseRatio)
        assertNull(totals.convertedNetRatio)
        assertNull(bucket.convertedNetRatio)
    }

    @Test
    fun `a currency without a rate and without money leaves the converted ratios answered`() {
        val totals = listOf(
            row("2026-01-01", "EUR", income = "100", expense = "25", net = "75", operations = 2, day = "2026-01-10"),
            row("2026-01-01", "USD", day = null),
        ).toCashflowTotals(january().firstStart, until("2026-02-01"), "EUR", ratesOn("2026-01-10" to "1"))

        assertEquals(BigDecimal("0.2500"), totals.convertedExpenseRatio)
        assertEquals(BigDecimal("0.7500"), totals.convertedNetRatio)
    }

    @Test
    fun `each bucket's net ratio divides its own figures, and one without income has none`() {
        val rates = ratesOn("2026-01-10" to "2", "2026-02-10" to "2", "2026-03-31" to "2", "2026-04-10" to "2")
        val buckets = listOf(
            row("2026-01-01", "USD", income = "100", expense = "49", net = "51", operations = 2, day = "2026-01-10"),
            row("2026-02-01", "USD", expense = "30", net = "-30", operations = 1, day = "2026-02-10"),
            row("2026-03-01", "USD", day = null),
            row("2026-04-01", "USD", income = "10", expense = "35", net = "-25", operations = 2, day = "2026-04-10"),
        ).toCashflowBuckets(Granularity.MONTH, LocalDate.parse("2026-04-30"), "EUR", rates)

        assertEquals(
            listOf(listOf(ratio("USD", "0.5100")), emptyList(), emptyList(), listOf(ratio("USD", "-2.5000"))),
            buckets.map { it.netRatio },
        )
        assertEquals(
            listOf(BigDecimal("0.5100"), null, null, BigDecimal("-2.5000")),
            buckets.map { it.convertedNetRatio },
        )
    }

    @Test
    fun `a bucket's net ratio leaves out a currency without income in that bucket`() {
        val buckets = listOf(
            row("2026-01-01", "EUR", income = "100", expense = "25", net = "75", operations = 2),
            row("2026-01-01", "USD", expense = "10", net = "-10", operations = 1),
            row("2026-02-01", "EUR", expense = "10", net = "-10", operations = 1),
            row("2026-02-01", "USD", income = "50", expense = "10", net = "40", operations = 2),
        ).toCashflowBuckets()

        assertEquals(listOf(ratio("EUR", "0.7500")), buckets[0].netRatio)
        assertEquals(listOf(ratio("USD", "0.8000")), buckets[1].netRatio)
    }

    @Test
    fun `a bucket covering the whole period answers the totals' net ratios`() {
        val rates = ratesOn("2026-01-10" to "2", "2026-01-20" to "3")
        val rows = listOf(
            row("2026-01-01", "USD", income = "100", expense = "10", net = "90", operations = 2, day = "2026-01-10"),
            row("2026-01-01", "GBP", income = "100", expense = "50", net = "50", operations = 2, day = "2026-01-20"),
        )

        val bucket = rows.toCashflowBuckets(Granularity.MONTH, LocalDate.parse("2026-01-31"), "EUR", rates).single()
        val totals = rows.toCashflowTotals(january().firstStart, until("2026-02-01"), "EUR", rates)

        assertEquals(BigDecimal("0.6600"), bucket.convertedNetRatio)
        assertEquals(totals.convertedNetRatio, bucket.convertedNetRatio)
        assertEquals(totals.netRatio, bucket.netRatio)
    }

    @Test
    fun `a day without a rate leaves only its own bucket without a converted net ratio`() {
        val buckets = listOf(
            row("2026-01-01", "USD", income = "100", net = "100", operations = 1, day = "2026-01-10"),
            row("2026-01-01", "USD", expense = "40", net = "-40", operations = 1, day = "2026-01-20"),
            row("2026-02-01", "USD", income = "100", expense = "40", net = "60", operations = 2, day = "2026-02-10"),
        ).toCashflowBuckets(Granularity.MONTH, LocalDate.parse("2026-02-28"), "EUR", ratesOn("2026-01-10" to "2", "2026-02-10" to "2"))

        assertNull(buckets[0].convertedNetRatio)
        assertEquals(listOf(ratio("USD", "0.6000")), buckets[0].netRatio)
        assertEquals(BigDecimal("0.6000"), buckets[1].convertedNetRatio)
    }

    @Test
    fun `a bucket with no account in the selection has no net ratio`() {
        val bucket = listOf(
            CashflowRow(LocalDate.parse("2026-01-01"), null, null, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0),
        ).toCashflowBuckets().single()

        assertEquals(emptyList(), bucket.netRatio)
        assertNull(bucket.convertedNetRatio)
    }

    private val noRates: Converter = { amount, _ -> ConvertibleAmount(amount.currency, amount.total, null, null) }

    private fun ratesOn(vararg rates: Pair<String, String>): Converter {
        val byDay = rates.associate { (day, rate) -> LocalDate.parse(day) to BigDecimal(rate) }
        return { amount, date ->
            val rate = byDay[date]
            ConvertibleAmount(amount.currency, amount.total, rate?.let { amount.total * it }, rate?.let { date })
        }
    }

    private fun List<CashflowRow>.toCashflowBuckets() = toCashflowBuckets(Granularity.MONTH, LocalDate.parse("2026-12-31"), "EUR", noRates)

    private fun List<CashflowRow>.toCashflowTotals(from: LocalDate, until: LocalDateTime) = toCashflowTotals(from, until, "EUR", noRates)

    private fun row(
        start: String,
        currency: String,
        income: String = "0",
        expense: String = "0",
        net: String = "0",
        operations: Long = 0,
        day: String? = start,
    ) = CashflowRow(
        LocalDate.parse(start),
        day?.let { LocalDate.parse(it) },
        currency,
        BigDecimal(income).setScale(4),
        BigDecimal(expense).setScale(4),
        BigDecimal(net).setScale(4),
        operations,
    )

    private fun amount(currency: String, total: String) = CurrencyAmount(currency, BigDecimal(total).setScale(4))

    private fun ratio(currency: String, ratio: String) = CurrencyRatio(currency, BigDecimal(ratio))

    private fun january() = StatisticBuckets.splitByBuckets(Granularity.MONTH, LocalDate.parse("2026-01-01"), LocalDate.parse("2026-01-31"))

    private fun february() =
        StatisticBuckets.splitByBuckets(Granularity.MONTH, LocalDate.parse("2026-01-01"), LocalDate.parse("2026-02-28"))

    private fun until(date: String) = LocalDate.parse(date).atStartOfDay()
}

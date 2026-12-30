package com.github.melancholic.fintrace.core.domain.statistic

import com.github.melancholic.fintrace.core.domain.entity.CategoryKind
import com.github.melancholic.fintrace.core.domain.entity.CategoryTotalRow
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.util.*
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Category totals up the tree (3.8) and the root's children ranked (3.8c): no Spring, no database. */
class CategoryFoldsTest {

    @Test
    fun `a parent with nothing booked to it rolls up its subcategories, up to the root`() {
        val totals = listOf(
            category(ROOT, null),
            category(FOOD, ROOT),
            category(GROCERIES, FOOD, "EUR", "200"),
            category(CAFES, FOOD, "EUR", "100"),
        ).totalsWithoutRatios()

        assertEquals(
            listOf(
                CategoryTotal(ROOT, null, amounts("EUR" to "300"), amounts()),
                CategoryTotal(FOOD, ROOT, amounts("EUR" to "300"), amounts()),
                CategoryTotal(GROCERIES, FOOD, amounts("EUR" to "200"), amounts("EUR" to "200")),
                CategoryTotal(CAFES, FOOD, amounts("EUR" to "100"), amounts("EUR" to "100")),
            ),
            totals,
        )
    }

    @Test
    fun `a parent's own operations are its selfTotal and part of its total`() {
        val totals = listOf(
            category(FOOD, null, "EUR", "50"),
            category(GROCERIES, FOOD, "EUR", "200"),
        ).totalsWithoutRatios()

        assertEquals(
            listOf(
                CategoryTotal(FOOD, null, amounts("EUR" to "250"), amounts("EUR" to "50")),
                CategoryTotal(GROCERIES, FOOD, amounts("EUR" to "200"), amounts("EUR" to "200")),
            ),
            totals,
        )
    }

    @Test
    fun `every level of a deep branch carries its descendants' total`() {
        val totals = listOf(
            category(ROOT, null),
            category(FOOD, ROOT),
            category(GROCERIES, FOOD),
            category(ORGANIC, GROCERIES, "EUR", "7"),
        ).totalsWithoutRatios()

        assertEquals(List(4) { amounts("EUR" to "7") }, totals.map { it.total })
        assertEquals(listOf(amounts(), amounts(), amounts(), amounts("EUR" to "7")), totals.map { it.selfTotal })
    }

    @Test
    fun `each currency is rolled up apart, ordered by code`() {
        val totals = listOf(
            category(FOOD, null),
            category(GROCERIES, FOOD, "EUR", "10"),
            category(GROCERIES, FOOD, "GBP", "4"),
            category(CAFES, FOOD, "USD", "3"),
            category(CAFES, FOOD, "EUR", "5"),
        ).totalsWithoutRatios()

        assertEquals(
            listOf(
                CategoryTotal(FOOD, null, amounts("EUR" to "15", "GBP" to "4", "USD" to "3"), amounts()),
                CategoryTotal(
                    GROCERIES,
                    FOOD,
                    amounts("EUR" to "10", "GBP" to "4"),
                    amounts("EUR" to "10", "GBP" to "4"),
                ),
                CategoryTotal(CAFES, FOOD, amounts("EUR" to "5", "USD" to "3"), amounts("EUR" to "5", "USD" to "3")),
            ),
            totals,
        )
    }

    @Test
    fun `a branch with no money in it is left out`() {
        val totals = listOf(
            category(ROOT, null),
            category(FOOD, ROOT),
            category(GROCERIES, FOOD, "EUR", "5"),
            category(TRANSPORT, ROOT),
            category(TAXI, TRANSPORT),
        ).totalsWithoutRatios()

        assertEquals(listOf(ROOT, FOOD, GROCERIES), totals.map { it.categoryId })
    }

    @Test
    fun `a tree with no amount anywhere answers nothing`() {
        assertEquals(emptyList(), listOf(category(ROOT, null), category(FOOD, ROOT)).totalsWithoutRatios())
        assertEquals(emptyList(), emptyList<CategoryTotalRow>().totalsWithoutRatios())
    }

    @Test
    fun `only the root's children are ranked, largest first, a subcategory counted in its parent`() {
        val totals = listOf(
            category(ROOT, null),
            category(FOOD, ROOT, "EUR", "3"),
            category(GROCERIES, FOOD, "EUR", "5"),
            category(TRANSPORT, ROOT, "EUR", "6"),
            category(TAXI, TRANSPORT, "EUR", "1"),
            category(CAFES, ROOT, "EUR", "2"),
        ).totalsWithoutRatios()

        val ranked = totals.childrenRanked(ROOT)

        assertEquals(listOf(FOOD, TRANSPORT, CAFES), ranked.map { it.categoryId })
        assertEquals(listOf(amounts("EUR" to "8"), amounts("EUR" to "7"), amounts("EUR" to "2")), ranked.map { it.total })
    }

    @Test
    fun `equal totals rank by categoryId as text`() {
        // Signed comparison would put the 8… id first; text order puts the 1… id first
        val low = UUID.fromString("10000000-0000-7000-8000-000000000000")
        val high = UUID.fromString("80000000-0000-7000-8000-000000000000")
        val totals = listOf(
            category(ROOT, null),
            category(high, ROOT, "EUR", "4"),
            category(low, ROOT, "EUR", "4"),
        ).totalsWithoutRatios()

        val ranked = totals.childrenRanked(ROOT)

        assertEquals(listOf(low, high), ranked.map { it.categoryId })
    }

    @Test
    fun `the kept rows and other add up to the root's total`() {
        val top = top(
            limit = 2,
            noRates,
            category(ROOT, null),
            category(FOOD, ROOT, "EUR", "8"),
            category(GROCERIES, FOOD, "EUR", "1.25"),
            category(TRANSPORT, ROOT, "EUR", "6"),
            category(CAFES, ROOT, "EUR", "2"),
            category(TAXI, ROOT, "EUR", "0.5"),
        )

        assertEquals(listOf(FOOD, TRANSPORT), top.rows.map { it.categoryId })
        assertEquals(amounts("EUR" to "2.5"), top.other)
        val kept = top.rows.sumOf { it.total.byCurrency.single().total }
        assertEquals(top.total.byCurrency.single().total, kept + top.other.byCurrency.single().total)
    }

    @Test
    fun `a category's byCurrency is its days summed, its own and its subtree's`() {
        val totals = listOf(
            category(FOOD, null, "EUR", "5", day = "2026-01-10"),
            category(GROCERIES, FOOD, "EUR", "10", day = "2026-01-10"),
            category(GROCERIES, FOOD, "EUR", "2.5", day = "2026-01-20"),
        ).totalsWithoutRatios()

        assertEquals(
            listOf(
                CategoryTotal(FOOD, null, amounts("EUR" to "17.5"), amounts("EUR" to "5")),
                CategoryTotal(GROCERIES, FOOD, amounts("EUR" to "12.5"), amounts("EUR" to "12.5")),
            ),
            totals,
        )
    }

    @Test
    fun `a parent's converted total is its children's plus its own, each day at its rate`() {
        val rates = ratesOn("2026-01-10" to "2", "2026-01-20" to "3")
        val totals = listOf(
            category(FOOD, null, "USD", "1", day = "2026-01-10"),
            category(GROCERIES, FOOD, "USD", "10", day = "2026-01-10"),
            category(CAFES, FOOD, "USD", "10", day = "2026-01-20"),
        ).toCategoryTotals("EUR", rates).associateBy { it.categoryId }

        assertEquals(BigDecimal("20.00"), totals.getValue(GROCERIES).total.converted!!.total)
        assertEquals(BigDecimal("30.00"), totals.getValue(CAFES).total.converted!!.total)
        // 1 × 2 + 10 × 2 + 10 × 3, the parent's own included
        assertEquals(BigDecimal("52.00"), totals.getValue(FOOD).total.converted!!.total)
        assertEquals(BigDecimal("2.00"), totals.getValue(FOOD).selfTotal.converted!!.total)
        // The oldest rate a figure used, as across currencies
        assertEquals(LocalDate.parse("2026-01-10"), totals.getValue(FOOD).total.converted!!.ratesAsOf)
    }

    @Test
    fun `a day without a rate anywhere in the subtree leaves the parent's currency uncovered`() {
        val rates = ratesOn("2026-01-10" to "2")
        val totals = listOf(
            category(FOOD, null),
            category(GROCERIES, FOOD, "USD", "10", day = "2026-01-10"),
            category(CAFES, FOOD, "USD", "10", day = "2026-01-20"),
        ).toCategoryTotals("EUR", rates).associateBy { it.categoryId }

        assertEquals(BigDecimal("20.00"), totals.getValue(GROCERIES).total.converted!!.total)
        assertNull(totals.getValue(CAFES).total.converted)
        assertNull(totals.getValue(FOOD).total.converted)
    }

    @Test
    fun `a category's ratio is its share of its parent, its own entries' their share of itself`() {
        val totals = listOf(
            category(ROOT, null),
            category(FOOD, ROOT, "EUR", "50"),
            category(GROCERIES, FOOD, "EUR", "200"),
            category(TRANSPORT, ROOT, "EUR", "750"),
        ).toCategoryTotals("EUR", noRates).associateBy { it.categoryId }

        assertEquals(mapOf("EUR" to null), totals.getValue(ROOT).total.ratios())
        assertEquals(mapOf("EUR" to "0.2500"), totals.getValue(FOOD).total.ratios())
        assertEquals(mapOf("EUR" to "0.7500"), totals.getValue(TRANSPORT).total.ratios())
        // Of Food's 250, not of the root's 1000: with Food's own 0.2 they make the whole
        assertEquals(mapOf("EUR" to "0.8000"), totals.getValue(GROCERIES).total.ratios())
        assertEquals(mapOf("EUR" to "0.2000"), totals.getValue(FOOD).selfTotal.ratios())
        assertEquals(mapOf("EUR" to "1.0000"), totals.getValue(GROCERIES).selfTotal.ratios())
    }

    @Test
    fun `each currency's ratio is over the parent's total in that currency`() {
        val totals = listOf(
            category(FOOD, null),
            category(GROCERIES, FOOD, "EUR", "10"),
            category(GROCERIES, FOOD, "USD", "1"),
            category(CAFES, FOOD, "EUR", "20"),
        ).toCategoryTotals("EUR", noRates).associateBy { it.categoryId }

        assertEquals(mapOf("EUR" to "0.3333", "USD" to "1.0000"), totals.getValue(GROCERIES).total.ratios())
        assertEquals(mapOf("EUR" to "0.6667"), totals.getValue(CAFES).total.ratios())
    }

    @Test
    fun `the converted ratio is over every currency, from figures not yet rounded`() {
        val rates = byCurrency("EUR" to "1", "USD" to "0.005")
        val totals = listOf(
            category(FOOD, null, "EUR", "0.01"),
            category(GROCERIES, FOOD, "USD", "1"),
        ).toCategoryTotals("EUR", rates).associateBy { it.categoryId }

        // 0.005 of 0.015; rounded to cents first, it would be 0 of 0.01
        assertEquals(BigDecimal("0.3333"), totals.getValue(GROCERIES).total.converted!!.ratio)
        assertEquals(BigDecimal("0.6667"), totals.getValue(FOOD).selfTotal.converted!!.ratio)
        assertNull(totals.getValue(FOOD).total.converted!!.ratio)
    }

    @Test
    fun `money without a rate in the category or its parent hides the converted ratio alone`() {
        val rates = byCurrency("EUR" to "1")
        val totals = listOf(
            category(ROOT, null),
            category(FOOD, ROOT, "EUR", "30"),
            category(GROCERIES, FOOD, "EUR", "10"),
            category(GROCERIES, FOOD, "USD", "5"),
            category(CAFES, FOOD, "EUR", "10"),
        ).toCategoryTotals("EUR", rates).associateBy { it.categoryId }

        val groceries = totals.getValue(GROCERIES).total
        assertEquals(BigDecimal("10.00"), groceries.converted!!.total)
        assertNull(groceries.converted!!.ratio)
        assertEquals(mapOf("EUR" to "0.2000", "USD" to "1.0000"), groceries.ratios())

        // Every euro of Cafes converts, but not its parent's dollars
        val cafes = totals.getValue(CAFES).total
        assertNull(cafes.converted!!.ratio)
        assertEquals(mapOf("EUR" to "0.2000"), cafes.ratios())
    }

    @Test
    fun `top's rows carry their share of the branch, its total and other none`() {
        val top = top(
            limit = 1,
            byCurrency("EUR" to "1"),
            category(ROOT, null),
            category(FOOD, ROOT, "EUR", "75"),
            category(CAFES, ROOT, "EUR", "25"),
        )

        val food = top.rows.single().total
        assertEquals(mapOf("EUR" to "0.7500"), food.ratios())
        assertEquals(BigDecimal("0.7500"), food.converted!!.ratio)
        assertEquals(mapOf("EUR" to null), top.total.ratios())
        assertNull(top.total.converted!!.ratio)
        assertEquals(mapOf("EUR" to null), top.other.ratios())
        assertNull(top.other.converted!!.ratio)
    }

    @Test
    fun `top ranks a small EUR row above a larger-looking RSD row by converted total`() {
        val rates = byCurrency("EUR" to "1", "RSD" to "0.0085")
        val top = top(
            limit = 2,
            rates,
            category(ROOT, null),
            category(TRANSPORT, ROOT, "RSD", "500"),
            category(FOOD, ROOT, "EUR", "10"),
        )

        // 500 RSD is 4.25 EUR
        assertEquals(listOf(FOOD, TRANSPORT), top.rows.map { it.categoryId })
    }

    @Test
    fun `top ranks a row with nothing covered after every converted one, by its own amount`() {
        val rates = byCurrency("EUR" to "1")
        val top = top(
            limit = 3,
            rates,
            category(ROOT, null),
            category(TAXI, ROOT, "USD", "1000"),
            category(CAFES, ROOT, "USD", "5000"),
            category(FOOD, ROOT, "EUR", "10"),
        )

        assertEquals(listOf(FOOD, CAFES, TAXI), top.rows.map { it.categoryId })
    }

    @Test
    fun `a partly covered row ranks after every fully covered one`() {
        val rates = byCurrency("EUR" to "1")
        val top = top(
            limit = 2,
            rates,
            category(ROOT, null),
            category(FOOD, ROOT, "EUR", "10"),
            category(FOOD, ROOT, "USD", "1000"),
            category(TRANSPORT, ROOT, "EUR", "5"),
        )

        // FOOD's converted 10 leaves its 1000 USD out, so it cannot outrank TRANSPORT's complete 5
        assertEquals(listOf(TRANSPORT, FOOD), top.rows.map { it.categoryId })
    }

    @Test
    fun `uncovered rows compare amounts only within one currency`() {
        val top = top(
            limit = 3,
            noRates,
            category(ROOT, null),
            category(FOOD, ROOT, "JPY", "5000"),
            category(TRANSPORT, ROOT, "GBP", "50"),
            category(CAFES, ROOT, "GBP", "80"),
        )

        assertEquals(listOf(CAFES, TRANSPORT, FOOD), top.rows.map { it.categoryId })
    }

    @Test
    fun `other converts the hidden rows' days, rounding once`() {
        val rates = byCurrency("USD" to "1.005")
        val top = top(
            limit = 1,
            rates,
            category(ROOT, null),
            category(FOOD, ROOT, "USD", "5"),
            category(CAFES, ROOT, "USD", "1"),
            category(TAXI, ROOT, "USD", "1"),
        )

        // Each hidden row rounds to 1.00 on its own; together they are 2.01, not 2.00
        assertEquals(amounts("USD" to "2"), CurrencyAmounts(top.other.byCurrency))
        assertEquals(BigDecimal("2.01"), top.other.converted!!.total)
    }

    @Test
    fun `top with nothing hidden answers an empty other`() {
        val top = top(limit = 5, noRates, category(ROOT, null), category(FOOD, ROOT, "EUR", "10"))

        assertEquals(CurrencyAmounts.EMPTY, top.other)
    }

    private fun top(
        limit: Int,
        convert: Converter,
        vararg rows: CategoryTotalRow
    ): TopCategories {
        val days = rows.toList()
        val totals = CategoryTotals(
            from = LocalDate.parse("2026-01-01"),
            to = LocalDate.parse("2026-01-31"),
            kind = CategoryKind.EXPENSE,
            rows = days.toCategoryTotals("EUR", convert),
        )
        return totals.toTop(limit, days, "EUR", convert)
    }

    // A fixed rate into EUR per currency, whatever the day; none for a currency not named
    private fun byCurrency(vararg rates: Pair<String, String>): Converter {
        val byCode = rates.associate { (currency, rate) -> currency to BigDecimal(rate) }
        return { amount, date ->
            val rate = byCode[amount.currency]
            ConvertibleAmount(amount.currency, amount.total, rate?.let { amount.total * it }, rate?.let { date })
        }
    }

    private val noRates: Converter = { amount, _ -> ConvertibleAmount(amount.currency, amount.total, null, null) }

    // A rate into EUR on each named day, none on any other
    private fun ratesOn(vararg rates: Pair<String, String>): Converter {
        val byDay = rates.associate { (day, rate) -> LocalDate.parse(day) to BigDecimal(rate) }
        return { amount, date ->
            val rate = byDay[date]
            ConvertibleAmount(amount.currency, amount.total, rate?.let { amount.total * it }, rate?.let { date })
        }
    }

    private fun List<CategoryTotalRow>.totalsWithoutRatios() = toCategoryTotals("EUR", noRates)
        .map { it.copy(total = it.total.withoutRatios(), selfTotal = it.selfTotal.withoutRatios()) }

    private fun CurrencyAmounts.withoutRatios() = copy(byCurrency = byCurrency.map { it.copy(ratio = null) })

    private fun CurrencyAmounts.ratios() = byCurrency.associate { it.currency to it.ratio?.toPlainString() }

    private fun category(
        id: UUID,
        parentId: UUID?,
        currency: String? = null,
        selfTotal: String? = null,
        day: String = "2026-01-10",
    ) = CategoryTotalRow(
        id,
        parentId,
        currency,
        selfTotal?.let { BigDecimal(it).setScale(4) },
        selfTotal?.let { LocalDate.parse(day) },
    )

    private fun amounts(vararg byCurrency: Pair<String, String>) =
        CurrencyAmounts(byCurrency.map { (currency, total) -> CurrencyAmount(currency, BigDecimal(total).setScale(4)) })

    private companion object {
        val ROOT: UUID = UUID.randomUUID()
        val FOOD: UUID = UUID.randomUUID()
        val GROCERIES: UUID = UUID.randomUUID()
        val ORGANIC: UUID = UUID.randomUUID()
        val CAFES: UUID = UUID.randomUUID()
        val TRANSPORT: UUID = UUID.randomUUID()
        val TAXI: UUID = UUID.randomUUID()
    }
}

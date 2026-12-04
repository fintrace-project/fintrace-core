package com.github.melancholic.fintrace.core.domain.statistic

import com.github.melancholic.fintrace.core.domain.entity.CategoryTotalRow
import java.math.BigDecimal
import java.time.LocalDate
import java.util.*

fun List<CategoryTotalRow>.toCategoryTotals(targetCurrency: String, convert: Converter): List<CategoryTotal> {
    val parents = parents()
    val booked = booked()
    val subtrees = booked.bySubtree(parents)
    val own = booked.groupBy { it.categoryId }

    return parents.keys.mapNotNull { id ->
        subtrees[id]?.let { days ->
            CategoryTotal(
                categoryId = id,
                parentId = parents[id],
                total = days.amounts(targetCurrency, convert),
                selfTotal = own[id].orEmpty().amounts(targetCurrency, convert),
            )
        }
    }
}

fun CategoryTotals.toTop(
    limit: Int,
    days: List<CategoryTotalRow>,
    targetCurrency: String,
    convert: Converter
): TopCategories {
    val root = rows.singleOrNull { it.parentId == null }
    val ranked = root?.let { rows.childrenRanked(it.categoryId) }.orEmpty()
    val subtrees = days.booked().bySubtree(days.parents())
    return TopCategories(
        from = from,
        to = to,
        kind = kind,
        rows = ranked.take(limit).map { TopCategory(it.categoryId, it.total) },
        total = root?.total ?: CurrencyAmounts.EMPTY,
        other = ranked.drop(limit)
            .flatMap { subtrees[it.categoryId].orEmpty() }
            .amounts(targetCurrency, convert),
    )
}

internal fun List<CategoryTotal>.childrenRanked(rootId: UUID): List<CategoryTotal> =
    filter { it.parentId == rootId }
        .sortedWith(
            compareBy<CategoryTotal> { it.fullyConverted == null }
                .thenByDescending { it.fullyConverted }
                .thenBy(nullsLast()) { it.singleCurrency?.currency }
                .thenByDescending { it.singleCurrency?.total }
                .thenBy { it.categoryId.toString() }
        )

private data class Booked(val categoryId: UUID, val currency: String, val day: LocalDate, val amount: BigDecimal)

private fun List<CategoryTotalRow>.parents() = associate { it.categoryId to it.parentId }

private fun List<CategoryTotalRow>.booked() = mapNotNull { row ->
    row.currency?.let { currency ->
        row.selfTotal?.let { amount -> row.day?.let { day -> Booked(row.categoryId, currency, day, amount) } }
    }
}

private fun List<Booked>.bySubtree(parents: Map<UUID, UUID?>): Map<UUID, List<Booked>> {
    val subtrees = mutableMapOf<UUID, MutableList<Booked>>()
    forEach { day ->
        generateSequence(day.categoryId) { parents[it] }.forEach { id ->
            subtrees.getOrPut(id) { mutableListOf() } += day
        }
    }
    return subtrees
}

private fun List<Booked>.amounts(targetCurrency: String, convert: Converter) =
    convertedSums(Booked::currency, Booked::amount, Booked::day, convert)
        .sortedBy { it.currency }
        .toAmounts(targetCurrency)

// A partly covered total would rank a row by the currencies that happened to have rates
private val CategoryTotal.fullyConverted: BigDecimal?
    get() = total.converted?.takeIf { it.coveredCurrencies.size == total.byCurrency.size }?.total

private val CategoryTotal.singleCurrency: CurrencyAmount?
    get() = total.byCurrency.singleOrNull()

package com.github.melancholic.fintrace.core.service

import com.github.melancholic.fintrace.core.dao.BalanceDAO
import com.github.melancholic.fintrace.core.dao.StatisticDAO
import com.github.melancholic.fintrace.core.domain.entity.CategoryKind
import com.github.melancholic.fintrace.core.domain.entity.CategoryTotalRow
import com.github.melancholic.fintrace.core.domain.statistic.*
import com.github.melancholic.fintrace.core.exception.ValidationError
import com.github.melancholic.fintrace.core.service.conversion.CurrencyConversionService
import com.github.melancholic.fintrace.core.util.TimestampProvider
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDate
import java.util.*

sealed interface StatisticService {

    fun getBalancesByAccounts(
        workspaceId: UUID,
        asOf: LocalDate,
        includeArchived: Boolean
    ): List<AccountBalance>

    fun getBalancesByCurrencies(
        workspaceId: UUID,
        asOf: LocalDate,
        includeArchived: Boolean,
        targetCurrency: String,
        since: LocalDate?
    ): CurrencyAmounts

    fun getBalancesSeries(
        workspaceId: UUID,
        granularity: Granularity,
        startDate: LocalDate?,
        endDate: LocalDate?,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
        targetCurrency: String
    ): BalancesSeries

    fun getCashflow(
        workspaceId: UUID,
        granularity: Granularity,
        startDate: LocalDate?,
        endDate: LocalDate?,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
        targetCurrency: String
    ): Cashflow

    fun getCategoryTotals(
        workspaceId: UUID,
        currency: String?,
        kind: CategoryKind,
        startDate: LocalDate?,
        endDate: LocalDate?,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
        targetCurrency: String
    ): CategoryTotals

    fun getTopCategories(
        workspaceId: UUID,
        limit: Int,
        currency: String?,
        kind: CategoryKind,
        startDate: LocalDate?,
        endDate: LocalDate?,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
        targetCurrency: String
    ): TopCategories
}

@Service
@Transactional(propagation = Propagation.MANDATORY, readOnly = true)
class StatisticServiceImpl(
    private val balanceDAO: BalanceDAO,
    private val statisticDAO: StatisticDAO,
    private val timestampProvider: TimestampProvider,
    private val currencyConversionService: CurrencyConversionService
) : StatisticService {

    override fun getBalancesByAccounts(
        workspaceId: UUID,
        asOf: LocalDate,
        includeArchived: Boolean
    ): List<AccountBalance> =
        balanceDAO.getBalancesByAccounts(workspaceId, asOf, includeArchived)

    override fun getBalancesByCurrencies(
        workspaceId: UUID,
        asOf: LocalDate,
        includeArchived: Boolean,
        targetCurrency: String,
        since: LocalDate?
    ): CurrencyAmounts {
        if (since != null && since.isAfter(asOf)) {
            throw ValidationError("'since' $since is after 'asOf' $asOf", "since")
        }
        return balanceDAO.getBalancesByCurrencies(workspaceId, asOf, includeArchived, since)
            .toCurrencyAmounts(targetCurrency, asOf, since, converterTo(targetCurrency))
    }

    override fun getBalancesSeries(
        workspaceId: UUID,
        granularity: Granularity,
        startDate: LocalDate?,
        endDate: LocalDate?,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
        targetCurrency: String
    ): BalancesSeries {
        val to = endDate ?: timestampProvider.now().toLocalDate()
        val from = startDate
            ?: statisticDAO.firstActivityDate(workspaceId, accountIds, includeArchived)
            ?: return emptySeries(granularity, to)
        if (from.isAfter(to)) {
            if (startDate != null) {
                throw ValidationError("'from' $from is after 'to' $to", "from")
            }
            return emptySeries(granularity, to)
        }

        val buckets = splitByBuckets(granularity, from, to)

        val rows = statisticDAO.getBalanceSeries(
            workspaceId,
            buckets,
            to.plusDays(1).atStartOfDay(),
            accountIds,
            includeArchived
        )

        return BalancesSeries(
            granularity = granularity,
            from = buckets.firstStart,
            to = buckets.end,
            buckets = rows.toSeriesBuckets(granularity, to, targetCurrency, converterTo(targetCurrency))
        )
    }

    override fun getCashflow(
        workspaceId: UUID,
        granularity: Granularity,
        startDate: LocalDate?,
        endDate: LocalDate?,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
        targetCurrency: String
    ): Cashflow {
        val to = endDate ?: timestampProvider.now().toLocalDate()
        val from = startDate
            ?: statisticDAO.firstOperationDate(workspaceId, accountIds, includeArchived)
            ?: return emptyCashflow(granularity, to)
        if (from.isAfter(to)) {
            if (startDate != null) {
                throw ValidationError("'from' $from is after 'to' $to", "from")
            }
            return emptyCashflow(granularity, to)
        }

        val splits = splitByBuckets(granularity, from, to)
        val until = to.plusDays(1).atStartOfDay()

        val rows = statisticDAO.getCashflow(
            workspaceId,
            splits,
            until,
            accountIds,
            includeArchived
        )
        val convert = converterTo(targetCurrency)

        return Cashflow(
            granularity = granularity,
            from = splits.firstStart,
            to = splits.end,
            buckets = rows.toCashflowBuckets(granularity, to, targetCurrency, convert),
            totals = rows.toCashflowTotals(splits.firstStart, until, targetCurrency, convert)
        )
    }

    override fun getCategoryTotals(
        workspaceId: UUID,
        currency: String?,
        kind: CategoryKind,
        startDate: LocalDate?,
        endDate: LocalDate?,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
        targetCurrency: String
    ): CategoryTotals {
        val days = categoryDays(workspaceId, currency, kind, startDate, endDate, accountIds, includeArchived)
        return days.toTotals(kind, targetCurrency)
    }

    override fun getTopCategories(
        workspaceId: UUID,
        limit: Int,
        currency: String?,
        kind: CategoryKind,
        startDate: LocalDate?,
        endDate: LocalDate?,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
        targetCurrency: String
    ): TopCategories {
        val days = categoryDays(workspaceId, currency, kind, startDate, endDate, accountIds, includeArchived)
        return days.toTotals(kind, targetCurrency)
            .toTop(limit, days.rows, targetCurrency, converterTo(targetCurrency))
    }

    // An empty period answers from = to and no rows, which folds to no category at all
    private fun categoryDays(
        workspaceId: UUID,
        currency: String?,
        kind: CategoryKind,
        startDate: LocalDate?,
        endDate: LocalDate?,
        accountIds: Set<UUID>,
        includeArchived: Boolean
    ): CategoryDays {
        val to = endDate ?: timestampProvider.now().toLocalDate()
        val from = startDate
            ?: statisticDAO.firstOperationDate(workspaceId, accountIds, includeArchived)
            ?: return CategoryDays(to, to, emptyList())
        if (from.isAfter(to)) {
            if (startDate != null) {
                throw ValidationError("'from' $from is after 'to' $to", "from")
            }
            return CategoryDays(to, to, emptyList())
        }

        val rows = statisticDAO.getCategoryTotals(
            workspaceId,
            currency,
            kind,
            from.atStartOfDay(),
            to.plusDays(1).atStartOfDay(),
            accountIds,
            includeArchived
        )
        return CategoryDays(from, to, rows)
    }

    private fun CategoryDays.toTotals(kind: CategoryKind, targetCurrency: String) = CategoryTotals(
        from = from,
        to = to,
        kind = kind,
        rows = rows.toCategoryTotals(targetCurrency, converterTo(targetCurrency))
    )

    private data class CategoryDays(val from: LocalDate, val to: LocalDate, val rows: List<CategoryTotalRow>)

    private fun splitByBuckets(
        granularity: Granularity,
        from: LocalDate,
        to: LocalDate
    ): StatisticBuckets {
        val buckets = StatisticBuckets.splitByBuckets(granularity, from, to)
        if (buckets.count > MAX_BUCKETS_LIMIT) {
            throw ValidationError(
                "$granularity from $from to $to is ${buckets.count} buckets, at most $MAX_BUCKETS_LIMIT",
                "granularity"
            )
        }
        return buckets
    }

    private fun emptySeries(
        granularity: Granularity,
        to: LocalDate
    ): BalancesSeries {
        val window = StatisticBuckets.splitByBuckets(granularity, to, to)
        return BalancesSeries(
            granularity = granularity,
            from = window.firstStart,
            to = window.end,
            buckets = emptyList()
        )
    }

    private fun emptyCashflow(
        granularity: Granularity,
        to: LocalDate
    ): Cashflow {
        val window = StatisticBuckets.splitByBuckets(granularity, to, to)
        return Cashflow(
            granularity = granularity,
            from = window.firstStart,
            to = window.end,
            buckets = emptyList(),
            totals = CashflowTotals.EMPTY
        )
    }

    private fun converterTo(targetCurrency: String): Converter {
        val today = timestampProvider.today()
        return { amount, date -> currencyConversionService.convertTo(amount, targetCurrency, minOf(date, today)) }
    }

    private companion object {
        const val MAX_BUCKETS_LIMIT: Int = 2000
    }
}
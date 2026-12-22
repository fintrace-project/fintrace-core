package com.github.melancholic.fintrace.core.service

import com.github.melancholic.fintrace.core.dao.BalanceDAO
import com.github.melancholic.fintrace.core.dao.StatisticDAO
import com.github.melancholic.fintrace.core.domain.entity.CategoryKind
import com.github.melancholic.fintrace.core.domain.entity.CategoryTotalRow
import com.github.melancholic.fintrace.core.domain.statistic.*
import com.github.melancholic.fintrace.core.exception.ValidationError
import com.github.melancholic.fintrace.core.service.conversion.CurrencyConversionService
import com.github.melancholic.fintrace.core.service.conversion.RATES_ZONE
import com.github.melancholic.fintrace.core.util.TimestampProvider
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDate
import java.time.ZoneId
import java.util.*

sealed interface StatisticService {

    fun getBalancesByAccounts(
        workspaceId: UUID,
        asOf: LocalDate,
        includeArchived: Boolean,
    ): List<AccountBalance>

    fun getBalancesByCurrencies(
        workspaceId: UUID,
        asOf: LocalDate,
        includeArchived: Boolean,
        targetCurrency: String,
        since: LocalDate?,
    ): CurrencyAmounts

    fun getBalancesSeries(
        workspaceId: UUID,
        zone: ZoneId,
        granularity: Granularity,
        startDate: LocalDate?,
        endDate: LocalDate?,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
        targetCurrency: String,
    ): BalancesSeries

    fun getCashflow(
        workspaceId: UUID,
        zone: ZoneId,
        granularity: Granularity,
        startDate: LocalDate?,
        endDate: LocalDate?,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
        includeTransfers: Boolean,
        targetCurrency: String,
    ): Cashflow

    fun getCategoryTotals(
        workspaceId: UUID,
        zone: ZoneId,
        currency: String?,
        kind: CategoryKind,
        startDate: LocalDate?,
        endDate: LocalDate?,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
        targetCurrency: String,
    ): CategoryTotals

    fun getTopCategories(
        workspaceId: UUID,
        zone: ZoneId,
        limit: Int,
        currency: String?,
        kind: CategoryKind,
        startDate: LocalDate?,
        endDate: LocalDate?,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
        targetCurrency: String,
    ): TopCategories

    fun getWeekdays(
        workspaceId: UUID,
        zone: ZoneId,
        startDate: LocalDate?,
        endDate: LocalDate?,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
        targetCurrency: String,
        day: LocalDate?,
    ): Weekdays
}

@Service
@Transactional(propagation = Propagation.MANDATORY, readOnly = true)
class StatisticServiceImpl(
    private val balanceDAO: BalanceDAO,
    private val statisticDAO: StatisticDAO,
    private val timestampProvider: TimestampProvider,
    private val currencyConversionService: CurrencyConversionService,
) : StatisticService {

    override fun getBalancesByAccounts(
        workspaceId: UUID,
        asOf: LocalDate,
        includeArchived: Boolean,
    ): List<AccountBalance> = balanceDAO.getBalancesByAccounts(workspaceId, asOf, includeArchived)

    override fun getBalancesByCurrencies(
        workspaceId: UUID,
        asOf: LocalDate,
        includeArchived: Boolean,
        targetCurrency: String,
        since: LocalDate?,
    ): CurrencyAmounts {
        if (since != null && since.isAfter(asOf)) {
            throw ValidationError("'since' $since is after 'asOf' $asOf", "since")
        }
        return balanceDAO.getBalancesByCurrencies(workspaceId, asOf, includeArchived, since)
            .toCurrencyAmounts(targetCurrency, asOf, since, converterTo(targetCurrency))
    }

    override fun getBalancesSeries(
        workspaceId: UUID,
        zone: ZoneId,
        granularity: Granularity,
        startDate: LocalDate?,
        endDate: LocalDate?,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
        targetCurrency: String,
    ): BalancesSeries {
        val to = endDate ?: timestampProvider.today(zone)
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
            includeArchived,
        )

        // Change starts at the first activity day's closing balance, or before a requested `from`
        val openingDay = if (startDate == null) from else buckets.firstStart.minusDays(1)
        val opening = SeriesOpening(
            openingDay,
            statisticDAO.getBalanceSeries(
                workspaceId,
                splitByBuckets(Granularity.DAY, openingDay, openingDay),
                openingDay.plusDays(1).atStartOfDay(),
                accountIds,
                includeArchived,
            ),
        )
        val convert = converterTo(targetCurrency)

        return BalancesSeries(
            granularity = granularity,
            from = buckets.firstStart,
            to = buckets.end,
            buckets = rows.toSeriesBuckets(granularity, to, opening, targetCurrency, convert),
            totals = rows.toSeriesTotals(granularity, to, opening, targetCurrency, convert),
            opening = opening.toAmounts(targetCurrency, convert),
        )
    }

    override fun getCashflow(
        workspaceId: UUID,
        zone: ZoneId,
        granularity: Granularity,
        startDate: LocalDate?,
        endDate: LocalDate?,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
        includeTransfers: Boolean,
        targetCurrency: String,
    ): Cashflow {
        if (includeTransfers && accountIds.size != 1) {
            throw ValidationError("'includeTransfers' needs exactly one account in 'accountIds'", "includeTransfers")
        }
        val to = endDate ?: timestampProvider.today(zone)
        val from = startDate
            ?: statisticDAO.firstOperationDate(workspaceId, accountIds, includeArchived, includeTransfers)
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
            includeArchived,
            includeTransfers,
        )
        val convert = converterTo(targetCurrency)

        return Cashflow(
            granularity = granularity,
            from = splits.firstStart,
            to = splits.end,
            buckets = rows.toCashflowBuckets(granularity, to, targetCurrency, convert),
            totals = rows.toCashflowTotals(splits.firstStart, until, targetCurrency, convert),
        )
    }

    override fun getCategoryTotals(
        workspaceId: UUID,
        zone: ZoneId,
        currency: String?,
        kind: CategoryKind,
        startDate: LocalDate?,
        endDate: LocalDate?,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
        targetCurrency: String,
    ): CategoryTotals {
        val days =
            categoryDays(workspaceId, currency, kind, startDate, endDate ?: timestampProvider.today(zone), accountIds, includeArchived)
        return days.toTotals(kind, targetCurrency)
    }

    override fun getTopCategories(
        workspaceId: UUID,
        zone: ZoneId,
        limit: Int,
        currency: String?,
        kind: CategoryKind,
        startDate: LocalDate?,
        endDate: LocalDate?,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
        targetCurrency: String,
    ): TopCategories {
        val days =
            categoryDays(workspaceId, currency, kind, startDate, endDate ?: timestampProvider.today(zone), accountIds, includeArchived)
        return days.toTotals(kind, targetCurrency)
            .toTop(limit, days.rows, targetCurrency, converterTo(targetCurrency))
    }

    override fun getWeekdays(
        workspaceId: UUID,
        zone: ZoneId,
        startDate: LocalDate?,
        endDate: LocalDate?,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
        targetCurrency: String,
        day: LocalDate?,
    ): Weekdays {
        val today = timestampProvider.today(zone)
        val requestedTo = endDate ?: today
        if (startDate != null && startDate.isAfter(requestedTo)) {
            throw ValidationError("'from' $startDate is after 'to' $requestedTo", "from")
        }

        val to = minOf(requestedTo, today)
        if (startDate != null && startDate.isAfter(to)) {
            if (day != null) throw ValidationError("'day' $day is after today $today", "day")
            return Weekdays.empty(startDate, requestedTo)
        }
        val from = startDate
            ?: statisticDAO.firstOperationDate(workspaceId, accountIds, includeArchived, false)?.takeIf { !it.isAfter(to) }
            ?: to

        if (day != null && (day !in from..to)) {
            throw ValidationError("'day' $day is outside $from to $to", "day")
        }

        val rows = statisticDAO.getCashflow(
            workspaceId,
            StatisticBuckets.splitByBuckets(Granularity.YEAR, from, to),
            to.plusDays(1).atStartOfDay(),
            accountIds,
            includeArchived,
            false,
        )
        return rows.toWeekdays(from, to, day, targetCurrency, converterTo(targetCurrency))
    }

    // An empty period answers from = to and no rows, which folds to no category at all
    private fun categoryDays(
        workspaceId: UUID,
        currency: String?,
        kind: CategoryKind,
        startDate: LocalDate?,
        to: LocalDate,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
    ): CategoryDays {
        val from = startDate
            ?: statisticDAO.firstOperationDate(workspaceId, accountIds, includeArchived, false, currency)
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
            includeArchived,
        )
        return CategoryDays(from, to, rows)
    }

    private fun CategoryDays.toTotals(kind: CategoryKind, targetCurrency: String) = CategoryTotals(
        from = from,
        to = to,
        kind = kind,
        rows = rows.toCategoryTotals(targetCurrency, converterTo(targetCurrency)),
    )

    private data class CategoryDays(
        val from: LocalDate,
        val to: LocalDate,
        val rows: List<CategoryTotalRow>,
    )

    private fun splitByBuckets(
        granularity: Granularity,
        from: LocalDate,
        to: LocalDate,
    ): StatisticBuckets {
        val buckets = StatisticBuckets.splitByBuckets(granularity, from, to)
        if (buckets.count > MAX_BUCKETS_LIMIT) {
            throw ValidationError(
                "$granularity from $from to $to is ${buckets.count} buckets, at most $MAX_BUCKETS_LIMIT",
                "granularity",
            )
        }
        return buckets
    }

    private fun emptySeries(granularity: Granularity, to: LocalDate): BalancesSeries {
        val window = StatisticBuckets.splitByBuckets(granularity, to, to)
        return BalancesSeries(
            granularity = granularity,
            from = window.firstStart,
            to = window.end,
            buckets = emptyList(),
            totals = CurrencyAmounts.EMPTY,
            opening = CurrencyAmounts.EMPTY,
        )
    }

    private fun emptyCashflow(granularity: Granularity, to: LocalDate): Cashflow {
        val window = StatisticBuckets.splitByBuckets(granularity, to, to)
        return Cashflow(
            granularity = granularity,
            from = window.firstStart,
            to = window.end,
            buckets = emptyList(),
            totals = CashflowTotals.EMPTY,
        )
    }

    private fun converterTo(targetCurrency: String): Converter {
        // No rate exists yet for a day still ahead in UTC, wherever the caller is
        val today = timestampProvider.today(RATES_ZONE)
        return { amount, date -> currencyConversionService.convertTo(amount, targetCurrency, minOf(date, today)) }
    }

    private companion object {
        const val MAX_BUCKETS_LIMIT: Int = 2000
    }
}

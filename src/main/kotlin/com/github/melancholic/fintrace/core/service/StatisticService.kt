package com.github.melancholic.fintrace.core.service

import com.github.melancholic.fintrace.core.dao.BalanceDAO
import com.github.melancholic.fintrace.core.dao.StatisticDAO
import com.github.melancholic.fintrace.core.dao.projection.CategoryProjectionDAO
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
        since: LocalDate?,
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
        categoryIds: Set<UUID>,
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
    private val categoryDAO: CategoryProjectionDAO,
) : StatisticService {

    override fun getBalancesByAccounts(
        workspaceId: UUID,
        asOf: LocalDate,
        includeArchived: Boolean,
        since: LocalDate?,
    ): List<AccountBalance> {
        requireBefore(since, asOf)
        return balanceDAO.getBalancesByAccounts(workspaceId, asOf, includeArchived, since)
    }

    override fun getBalancesByCurrencies(
        workspaceId: UUID,
        asOf: LocalDate,
        includeArchived: Boolean,
        targetCurrency: String,
        since: LocalDate?,
    ): CurrencyAmounts {
        requireBefore(since, asOf)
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
            cappedToday(endDate, zone),
            accountIds,
            includeArchived,
        )

        // Change starts at the first activity day's closing balance, or before a requested `from`
        val openingDay = cappedToday(if (startDate == null) from else buckets.firstStart.minusDays(1), zone)
        val opening = SeriesOpening(
            openingDay,
            statisticDAO.getBalanceSeries(
                workspaceId,
                splitByBuckets(Granularity.DAY, openingDay, openingDay),
                openingDay,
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
        categoryIds: Set<UUID>,
    ): Cashflow {
        if (includeTransfers && accountIds.size != 1) {
            throw ValidationError("'includeTransfers' needs exactly one account in 'accountIds'", "includeTransfers")
        }
        val subtrees = categoryIds.flatMap { categoryDAO.findSubtreeIds(workspaceId, it) }.toSet()
        val to = endDate ?: timestampProvider.today(zone)
        val from = startDate
            ?: statisticDAO.firstOperationDate(
                workspaceId,
                accountIds,
                includeArchived,
                includeTransfers,
                categoryIds = subtrees,
            )
            ?: return emptyCashflow(granularity, to)
        if (from.isAfter(to)) {
            if (startDate != null) {
                throw ValidationError("'from' $from is after 'to' $to", "from")
            }
            return emptyCashflow(granularity, to)
        }

        val splits = splitByBuckets(granularity, from, to)

        val rows = statisticDAO.getCashflow(
            workspaceId,
            splits,
            cappedToday(endDate, zone).plusDays(1).atStartOfDay(),
            accountIds,
            includeArchived,
            includeTransfers,
            subtrees,
        )
        val convert = converterTo(targetCurrency)

        return Cashflow(
            granularity = granularity,
            from = splits.firstStart,
            to = splits.end,
            buckets = rows.toCashflowBuckets(granularity, to, targetCurrency, convert),
            // The daily average divides by the whole period: up to today it would be zero days, or fewer, for one ahead
            totals = rows.toCashflowTotals(splits.firstStart, to.plusDays(1).atStartOfDay(), targetCurrency, convert),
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
            categoryDays(workspaceId, zone, currency, kind, startDate, endDate, accountIds, includeArchived)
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
            categoryDays(workspaceId, zone, currency, kind, startDate, endDate, accountIds, includeArchived)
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

        val to = cappedToday(endDate, zone)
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
            emptySet(),
        )
        return rows.toWeekdays(from, to, day, targetCurrency, converterTo(targetCurrency))
    }

    // An empty period answers from = to and no rows, which folds to no category at all
    private fun categoryDays(
        workspaceId: UUID,
        zone: ZoneId,
        currency: String?,
        kind: CategoryKind,
        startDate: LocalDate?,
        endDate: LocalDate?,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
    ): CategoryDays {
        val to = endDate ?: timestampProvider.today(zone)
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
            cappedToday(endDate, zone).plusDays(1).atStartOfDay(),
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

    private fun cappedToday(endDate: LocalDate?, zone: ZoneId): LocalDate =
        minOf(endDate ?: timestampProvider.today(zone), timestampProvider.today(zone))

    private fun requireBefore(since: LocalDate?, asOf: LocalDate) {
        if (since != null && since.isAfter(asOf)) {
            throw ValidationError("'since' $since is after 'asOf' $asOf", "since")
        }
    }

    private companion object {
        const val MAX_BUCKETS_LIMIT: Int = 2000
    }
}

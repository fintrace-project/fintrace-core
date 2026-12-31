package com.github.melancholic.fintrace.core.facade

import com.github.melancholic.fintrace.core.domain.entity.CategoryKind
import com.github.melancholic.fintrace.core.domain.entity.Workspace
import com.github.melancholic.fintrace.core.domain.statistic.*
import com.github.melancholic.fintrace.core.exception.ValidationError
import com.github.melancholic.fintrace.core.security.IdentityProvider
import com.github.melancholic.fintrace.core.service.StatisticService
import com.github.melancholic.fintrace.core.service.WorkspaceService
import com.github.melancholic.fintrace.core.validation.AccountValidationService
import com.github.melancholic.fintrace.core.validation.CategoryValidationService
import com.github.melancholic.fintrace.core.validation.CurrencyValidator
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDate
import java.time.ZoneId
import java.util.*

sealed interface StatisticFacade : RestFacade {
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
        targetCurrency: String?,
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
        targetCurrency: String?,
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
        targetCurrency: String?,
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
        targetCurrency: String?,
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
        targetCurrency: String?,
    ): TopCategories

    fun getWeekdays(
        workspaceId: UUID,
        zone: ZoneId,
        startDate: LocalDate?,
        endDate: LocalDate?,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
        targetCurrency: String?,
        day: LocalDate?,
    ): Weekdays
}

@Service
@Transactional(readOnly = true)
class StatisticFacadeImpl(
    private val workspaceService: WorkspaceService,
    private val identityProvider: IdentityProvider,
    private val statisticService: StatisticService,
    private val accountValidationService: AccountValidationService,
    private val categoryValidationService: CategoryValidationService,
) : StatisticFacade {

    override fun getBalancesByAccounts(
        workspaceId: UUID,
        asOf: LocalDate,
        includeArchived: Boolean,
        since: LocalDate?,
    ): List<AccountBalance> {
        val workspace = workspaceService.requireReadable(identityProvider.currentUserId(), workspaceId)
        return statisticService.getBalancesByAccounts(workspace.id, asOf, includeArchived, since)
    }

    override fun getBalancesByCurrencies(
        workspaceId: UUID,
        asOf: LocalDate,
        includeArchived: Boolean,
        targetCurrency: String?,
        since: LocalDate?,
    ): CurrencyAmounts {
        val workspace = workspaceService.requireReadable(identityProvider.currentUserId(), workspaceId)
        val target = resolveTarget(targetCurrency, workspace)
        return statisticService.getBalancesByCurrencies(workspace.id, asOf, includeArchived, target, since)
    }

    override fun getBalancesSeries(
        workspaceId: UUID,
        zone: ZoneId,
        granularity: Granularity,
        startDate: LocalDate?,
        endDate: LocalDate?,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
        targetCurrency: String?,
    ): BalancesSeries {
        val workspace = workspaceService.requireReadable(identityProvider.currentUserId(), workspaceId)
        val target = resolveTarget(targetCurrency, workspace)
        if (accountIds.isNotEmpty()) {
            accountValidationService.checkExists(workspace.id, accountIds, true, "accountIds")
        }
        return statisticService.getBalancesSeries(
            workspace.id,
            zone,
            granularity,
            startDate,
            endDate,
            accountIds,
            includeArchived,
            target,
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
        targetCurrency: String?,
        categoryIds: Set<UUID>,
    ): Cashflow {
        val workspace = workspaceService.requireReadable(identityProvider.currentUserId(), workspaceId)
        val target = resolveTarget(targetCurrency, workspace)
        if (accountIds.isNotEmpty()) {
            accountValidationService.checkExists(workspace.id, accountIds, true, "accountIds")
        }
        if (categoryIds.isNotEmpty()) {
            categoryValidationService.checkExists(workspace.id, categoryIds, "categoryIds")
        }
        return statisticService.getCashflow(
            workspace.id,
            zone,
            granularity,
            startDate,
            endDate,
            accountIds,
            includeArchived,
            includeTransfers,
            target,
            categoryIds,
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
        targetCurrency: String?,
    ): CategoryTotals {
        val workspace = workspaceService.requireReadable(identityProvider.currentUserId(), workspaceId)
        val target = resolveTarget(targetCurrency, workspace)
        if (accountIds.isNotEmpty()) {
            accountValidationService.checkExists(workspace.id, accountIds, true, "accountIds")
        }
        if (currency != null) {
            CurrencyValidator.requireKnown(currency, "currency")
        }

        return statisticService.getCategoryTotals(
            workspace.id,
            zone,
            currency,
            kind,
            startDate,
            endDate,
            accountIds,
            includeArchived,
            target,
        )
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
        targetCurrency: String?,
    ): TopCategories {
        validateLimit(limit)
        val workspace = workspaceService.requireReadable(identityProvider.currentUserId(), workspaceId)
        val target = resolveTarget(targetCurrency, workspace)
        if (currency != null) {
            CurrencyValidator.requireKnown(currency, "currency")
        }
        if (accountIds.isNotEmpty()) {
            accountValidationService.checkExists(workspace.id, accountIds, true, "accountIds")
        }

        return statisticService.getTopCategories(
            workspace.id,
            zone,
            limit,
            currency,
            kind,
            startDate,
            endDate,
            accountIds,
            includeArchived,
            target,
        )
    }

    override fun getWeekdays(
        workspaceId: UUID,
        zone: ZoneId,
        startDate: LocalDate?,
        endDate: LocalDate?,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
        targetCurrency: String?,
        day: LocalDate?,
    ): Weekdays {
        val workspace = workspaceService.requireReadable(identityProvider.currentUserId(), workspaceId)
        val target = resolveTarget(targetCurrency, workspace)
        if (accountIds.isNotEmpty()) {
            accountValidationService.checkExists(workspace.id, accountIds, true, "accountIds")
        }

        return statisticService.getWeekdays(
            workspace.id,
            zone,
            startDate,
            endDate,
            accountIds,
            includeArchived,
            target,
            day,
        )
    }

    private fun resolveTarget(targetCurrency: String?, workspace: Workspace): String {
        if (targetCurrency != null) {
            CurrencyValidator.requireKnown(targetCurrency, "targetCurrency")
        }
        return targetCurrency ?: workspace.defaultCurrency
    }

    private fun validateLimit(limit: Int) {
        if (limit !in 1..100) {
            throw ValidationError("Limit must be between 1 and 100", "limit")
        }
    }
}

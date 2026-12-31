package com.github.melancholic.fintrace.core.api.v1.controller

import com.github.melancholic.fintrace.core.api.v1.dto.*
import com.github.melancholic.fintrace.core.api.v1.mapper.*
import com.github.melancholic.fintrace.core.config.STATISTICS_AREA_API_PATH
import com.github.melancholic.fintrace.core.domain.entity.CategoryKind
import com.github.melancholic.fintrace.core.domain.statistic.AccountBalance
import com.github.melancholic.fintrace.core.domain.statistic.Granularity
import com.github.melancholic.fintrace.core.facade.StatisticFacade
import com.github.melancholic.fintrace.core.util.TimestampProvider
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.responses.ApiResponses
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*
import java.time.LocalDate
import java.time.ZoneId
import java.util.*

@RestController
@RequestMapping(STATISTICS_AREA_API_PATH)
@Tag(name = "Statistics")
class StatisticsRestController(
    private val statisticFacade: StatisticFacade,
    private val mapper: AccountBalanceMapper,
    private val currencyAmountsMapper: CurrencyAmountsMapper,
    private val balanceSeriesMapper: BalanceSeriesMapper,
    private val cashflowMapper: CashflowMapper,
    private val categoryTotalsMapper: CategoryTotalsMapper,
    private val topCategoriesMapper: TopCategoriesMapper,
    private val weekdaysMapper: WeekdaysMapper,
    private val timestampProvider: TimestampProvider,
) {

    @Operation(summary = "List account balances")
    @ApiResponses(
        ApiResponse(
            responseCode = "200",
            description = "One row per account, in its own currency, as of the end of `asOf`",
        ),
        ApiResponse(
            responseCode = "400",
            description = "Malformed `asOf`, `since` or `includeArchived`, `since` after `asOf`, or a missing or unknown `timeZone`",
        ),
        ApiResponse(responseCode = "404", description = "No such workspace for this caller"),
    )
    @GetMapping("/balances/accounts")
    fun getBalancesByAccounts(
        @PathVariable("workspaceId") workspaceId: UUID,
        @Parameter(description = ZONE_DESCRIPTION) @RequestParam("timeZone") zone: ZoneId,
        @RequestParam("asOf", required = false) asOfRequested: LocalDate?,
        @RequestParam("since", required = false) since: LocalDate?,
        @RequestParam(value = "includeArchived", required = false, defaultValue = "true") includeArchived: Boolean,
    ): ResponseEntity<BalancesByAccountsResponse> {
        val asOf = asOfRequested ?: timestampProvider.today(zone)
        val balancesList: List<AccountBalance> =
            statisticFacade.getBalancesByAccounts(workspaceId, asOf, includeArchived, since)
        return ResponseEntity
            .ok(
                BalancesByAccountsResponse(
                    asOf = asOf,
                    balances = mapper.toResponseList(balancesList),
                ),
            )
    }

    @Operation(summary = "Total balances per currency")
    @ApiResponses(
        ApiResponse(
            responseCode = "200",
            description = "One total per currency the accounts hold, ordered by code, as of the end of `asOf`",
        ),
        ApiResponse(
            responseCode = "400",
            description = "Malformed `asOf`, `since` or `includeArchived`, `since` after `asOf`, an unknown `targetCurrency`, " +
                "or a missing or unknown `timeZone`",
        ),
        ApiResponse(responseCode = "404", description = "No such workspace for this caller"),
    )
    @GetMapping("/balances/currencies")
    fun getBalancesByCurrencies(
        @PathVariable("workspaceId") workspaceId: UUID,
        @Parameter(description = ZONE_DESCRIPTION) @RequestParam("timeZone") zone: ZoneId,
        @RequestParam("asOf", required = false) asOfRequested: LocalDate?,
        @RequestParam("since", required = false) since: LocalDate?,
        @RequestParam(value = "includeArchived", required = false, defaultValue = "true") includeArchived: Boolean,
        @RequestParam("targetCurrency", required = false) targetCurrency: String?,
    ): ResponseEntity<BalancesByCurrenciesResponse> {
        val asOf = asOfRequested ?: timestampProvider.today(zone)
        val result = statisticFacade.getBalancesByCurrencies(workspaceId, asOf, includeArchived, targetCurrency, since)
        return ResponseEntity
            .ok(
                BalancesByCurrenciesResponse(
                    asOf = asOf,
                    totals = currencyAmountsMapper.toResponse(result),
                ),
            )
    }

    @Operation(summary = "Balance over time")
    @ApiResponses(
        ApiResponse(
            responseCode = "200",
            description = "One bucket per calendar period, each the balance per currency at its end; bounds widened to whole buckets",
        ),
        ApiResponse(
            responseCode = "400",
            description = "Missing or unknown `granularity` or `timeZone`, more than 2,000 buckets, `from` after `to`, " +
                "an unknown `targetCurrency`, or an `accountIds` not in this workspace",
        ),
        ApiResponse(responseCode = "404", description = "No such workspace for this caller"),
    )
    @GetMapping("/balances/series")
    fun getBalancesSeries(
        @PathVariable("workspaceId") workspaceId: UUID,
        @Parameter(description = ZONE_DESCRIPTION) @RequestParam("timeZone") zone: ZoneId,
        @RequestParam("granularity", required = true) granularity: Granularity,
        @RequestParam("from", required = false) startDate: LocalDate?,
        @RequestParam("to", required = false) endDate: LocalDate?,
        @RequestParam("accountIds", required = false) accountIds: Set<UUID> = setOf(),
        @RequestParam("includeArchived", required = false, defaultValue = "true") includeArchived: Boolean,
        @RequestParam("targetCurrency", required = false) targetCurrency: String?,
    ): ResponseEntity<BalancesSeriesResponse> {
        val result =
            statisticFacade.getBalancesSeries(
                workspaceId,
                zone,
                granularity,
                startDate,
                endDate,
                accountIds,
                includeArchived,
                targetCurrency
            )
        return ResponseEntity.ok(balanceSeriesMapper.toResponse(result))
    }

    @Operation(summary = "Income and expenses over time")
    @ApiResponses(
        ApiResponse(
            responseCode = "200",
            description = "One bucket per calendar period with its income, expense, net and operations per currency, transfers excluded; " +
                "the period's totals and daily averages beside them",
        ),
        ApiResponse(
            responseCode = "400",
            description = "Missing or unknown `granularity` or `timeZone`, more than 2,000 buckets, `from` after `to`, " +
                "an unknown `targetCurrency`, or an `accountIds` or `categoryIds` not in this workspace",
        ),
        ApiResponse(responseCode = "404", description = "No such workspace for this caller"),
    )
    @GetMapping("/cashflow")
    fun getCashflow(
        @PathVariable("workspaceId") workspaceId: UUID,
        @Parameter(description = ZONE_DESCRIPTION) @RequestParam("timeZone") zone: ZoneId,
        @RequestParam("granularity", required = true) granularity: Granularity,
        @RequestParam("from", required = false) startDate: LocalDate?,
        @RequestParam("to", required = false) endDate: LocalDate?,
        @RequestParam("accountIds", required = false) accountIds: Set<UUID> = setOf(),
        @RequestParam("includeArchived", required = false, defaultValue = "true") includeArchived: Boolean,
        @RequestParam("includeTransfers", required = false, defaultValue = "false") includeTransfers: Boolean,
        @RequestParam("targetCurrency", required = false) targetCurrency: String?,
        @RequestParam("categoryIds", required = false) categoryIds: Set<UUID> = emptySet(),
    ): ResponseEntity<CashflowResponse> {
        val result = statisticFacade.getCashflow(
            workspaceId,
            zone,
            granularity,
            startDate,
            endDate,
            accountIds,
            includeArchived,
            includeTransfers,
            targetCurrency,
            categoryIds,
        )
        return ResponseEntity.ok(cashflowMapper.toResponse(result))
    }

    @Operation(summary = "Totals per category")
    @ApiResponses(
        ApiResponse(
            responseCode = "200",
            description = "One row per category with operations of `kind` in the period, its total per currency; transfers excluded",
        ),
        ApiResponse(
            responseCode = "400",
            description =
            "Missing or unknown `kind`, `mode` or `timeZone`, an unknown `currency` or `targetCurrency`, `from` after `to`, " +
                "or an `accountIds` not in this workspace",
        ),
        ApiResponse(responseCode = "404", description = "No such workspace for this caller"),
        ApiResponse(responseCode = "409", description = "`mode` not supported yet"),
    )
    @GetMapping("/categories/totals")
    fun getCategoryTotals(
        @PathVariable("workspaceId") workspaceId: UUID,
        @Parameter(description = ZONE_DESCRIPTION) @RequestParam("timeZone") zone: ZoneId,
        @RequestParam("currency", required = false) currency: String?,
        @RequestParam("kind", required = true) kind: CategoryKind,
        @RequestParam("from", required = false) startDate: LocalDate?,
        @RequestParam("to", required = false) endDate: LocalDate?,
        @RequestParam("accountIds", required = false) accountIds: Set<UUID> = setOf(),
        @RequestParam("includeArchived", required = false, defaultValue = "true") includeArchived: Boolean,
        @RequestParam("targetCurrency", required = false) targetCurrency: String?,
    ): ResponseEntity<CategoryTotalsResponse> {
        val result = statisticFacade.getCategoryTotals(
            workspaceId,
            zone,
            currency,
            kind,
            startDate,
            endDate,
            accountIds,
            includeArchived,
            targetCurrency,
        )
        return ResponseEntity.ok(categoryTotalsMapper.toResponse(result))
    }

    @Operation(summary = "Largest top-level categories")
    @ApiResponses(
        ApiResponse(
            responseCode = "200",
            description = "The branch's total, its `limit` largest top-level categories and the rest as `other`; transfers excluded",
        ),
        ApiResponse(
            responseCode = "400",
            description =
            "Missing or unknown `kind` or `timeZone`, an unknown `currency` or `targetCurrency`, missing `limit` or outside " +
                "1 to 100, `from` after `to`, or an `accountIds` not in this workspace",
        ),
        ApiResponse(responseCode = "404", description = "No such workspace for this caller"),
    )
    @GetMapping("/categories/top")
    fun getTopCategories(
        @PathVariable("workspaceId") workspaceId: UUID,
        @Parameter(description = ZONE_DESCRIPTION) @RequestParam("timeZone") zone: ZoneId,
        @RequestParam("limit", required = true) limit: Int,
        @RequestParam("currency", required = false) currency: String?,
        @RequestParam("kind", required = true) kind: CategoryKind,
        @RequestParam("from", required = false) startDate: LocalDate?,
        @RequestParam("to", required = false) endDate: LocalDate?,
        @RequestParam("accountIds", required = false) accountIds: Set<UUID> = setOf(),
        @RequestParam("includeArchived", required = false, defaultValue = "true") includeArchived: Boolean,
        @RequestParam("targetCurrency", required = false) targetCurrency: String?,
    ): ResponseEntity<TopCategoriesResponse> {
        val result = statisticFacade.getTopCategories(
            workspaceId,
            zone,
            limit,
            currency,
            kind,
            startDate,
            endDate,
            accountIds,
            includeArchived,
            targetCurrency,
        )
        return ResponseEntity.ok(topCategoriesMapper.toResponse(result))
    }

    @Operation(summary = "Spending by weekday")
    @ApiResponses(
        ApiResponse(
            responseCode = "200",
            description = "Seven rows, Monday first: each weekday's average spending up to today, quiet days at zero, " +
                "and its ratio to the daily mean; with `day`, that day's spending against its weekday's average",
        ),
        ApiResponse(
            responseCode = "400",
            description = "`from` after `to`, `day` outside the period or after today, an unknown `targetCurrency`, " +
                "an `accountIds` not in this workspace, or a missing or unknown `timeZone`",
        ),
        ApiResponse(responseCode = "404", description = "No such workspace for this caller"),
    )
    @GetMapping("/weekdays")
    fun getWeekdays(
        @PathVariable("workspaceId") workspaceId: UUID,
        @Parameter(description = ZONE_DESCRIPTION) @RequestParam("timeZone") zone: ZoneId,
        @RequestParam("from", required = false) startDate: LocalDate?,
        @RequestParam("to", required = false) endDate: LocalDate?,
        @RequestParam("accountIds", required = false) accountIds: Set<UUID> = setOf(),
        @RequestParam("includeArchived", required = false, defaultValue = "true") includeArchived: Boolean,
        @RequestParam("targetCurrency", required = false) targetCurrency: String?,
        @RequestParam("day", required = false) day: LocalDate?,
    ): ResponseEntity<WeekdaysResponse> {
        val result = statisticFacade.getWeekdays(
            workspaceId,
            zone,
            startDate,
            endDate,
            accountIds,
            includeArchived,
            targetCurrency,
            day,
        )
        return ResponseEntity.ok(weekdaysMapper.toResponse(result))
    }

    private companion object {
        const val ZONE_DESCRIPTION = "The caller's IANA time zone; it decides which day is today"
    }
}

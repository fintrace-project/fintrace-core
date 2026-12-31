package com.github.melancholic.fintrace.core.dao

import com.github.melancholic.fintrace.core.domain.entity.BalanceSeriesRow
import com.github.melancholic.fintrace.core.domain.entity.CashflowRow
import com.github.melancholic.fintrace.core.domain.entity.CategoryKind
import com.github.melancholic.fintrace.core.domain.entity.CategoryTotalRow
import com.github.melancholic.fintrace.core.domain.statistic.StatisticBuckets
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.*

interface StatisticDAO {
    fun firstActivityDate(
        workspaceId: UUID,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
    ): LocalDate?

    fun firstOperationDate(
        workspaceId: UUID,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
        includeTransfers: Boolean,
        currency: String? = null,
        categoryIds: Set<UUID> = emptySet(),
    ): LocalDate?

    fun getBalanceSeries(
        workspaceId: UUID,
        buckets: StatisticBuckets,
        to: LocalDate,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
    ): List<BalanceSeriesRow>

    fun getCashflow(
        workspaceId: UUID,
        buckets: StatisticBuckets,
        until: LocalDateTime,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
        includeTransfers: Boolean,
        categoryIds: Set<UUID>,
    ): List<CashflowRow>

    fun getCategoryTotals(
        workspaceId: UUID,
        currency: String?,
        kind: CategoryKind,
        from: LocalDateTime,
        until: LocalDateTime,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
    ): List<CategoryTotalRow>

    fun getUsedCurrencies(): Set<String>
}

@Repository
class StatisticDAOImpl(
    private val jdbc: JdbcClient,
) : StatisticDAO {

    override fun firstActivityDate(
        workspaceId: UUID,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
    ): LocalDate? = jdbc.sql(SELECT_FIRST_ACTIVITY_DATE)
        .param("workspaceId", workspaceId)
        .param("accountIds", accountIds.takeIf { it.isNotEmpty() }?.toTypedArray())
        .param("includeArchived", includeArchived)
        .query(LocalDate::class.java)
        .optional()
        .orElse(null)

    override fun firstOperationDate(
        workspaceId: UUID,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
        includeTransfers: Boolean,
        currency: String?,
        categoryIds: Set<UUID>,
    ): LocalDate? = jdbc.sql(SELECT_FIRST_OPERATION_DATE)
        .param("workspaceId", workspaceId)
        .param("accountIds", accountIds.takeIf { it.isNotEmpty() }?.toTypedArray())
        .param("includeArchived", includeArchived)
        .param("includeTransfers", includeTransfers)
        .param("currency", currency)
        .param("categoryIds", categoryIds.takeIf { it.isNotEmpty() }?.toTypedArray())
        .query(LocalDate::class.java)
        .optional()
        .orElse(null)

    override fun getBalanceSeries(
        workspaceId: UUID,
        buckets: StatisticBuckets,
        to: LocalDate,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
    ): List<BalanceSeriesRow> {
        val builder = jdbc.sql(SELECT_BALANCE_SERIES)
            .param("workspaceId", workspaceId)
            .param("firstStart", buckets.firstStart)
            .param("lastStart", buckets.lastStart)
            .param("step", buckets.granularity.postgresInterval())
            .param("to", to)
            .param("accountIds", accountIds.takeIf { it.isNotEmpty() }?.toTypedArray())
            .param("includeArchived", includeArchived)

        return builder
            .query { rs, _ ->
                BalanceSeriesRow(
                    rs.getObject("bucket_start", LocalDate::class.java),
                    rs.getString("currency"),
                    rs.getBigDecimal("total"),
                )
            }.list()
    }

    override fun getCashflow(
        workspaceId: UUID,
        buckets: StatisticBuckets,
        until: LocalDateTime,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
        includeTransfers: Boolean,
        categoryIds: Set<UUID>,
    ): List<CashflowRow> {
        val builder = jdbc.sql(SELECT_BALANCE_CASHFLOW)
            .param("workspaceId", workspaceId)
            .param("firstStart", buckets.firstStart.atStartOfDay())
            .param("lastStart", buckets.lastStart.atStartOfDay())
            .param("unit", buckets.granularity.postgresUnit)
            .param("until", until)
            .param("accountIds", accountIds.takeIf { it.isNotEmpty() }?.toTypedArray())
            .param("includeArchived", includeArchived)
            .param("includeTransfers", includeTransfers)
            .param("categoryIds", categoryIds.takeIf { it.isNotEmpty() }?.toTypedArray())
        return builder
            .query { rs, _ ->
                CashflowRow(
                    rs.getObject("bucket_start", LocalDate::class.java),
                    rs.getObject("day", LocalDate::class.java),
                    rs.getString("currency"),
                    rs.getBigDecimal("income"),
                    rs.getBigDecimal("expense"),
                    rs.getBigDecimal("net"),
                    rs.getLong("operations"),
                )
            }.list()
    }

    override fun getCategoryTotals(
        workspaceId: UUID,
        currency: String?,
        kind: CategoryKind,
        from: LocalDateTime,
        until: LocalDateTime,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
    ): List<CategoryTotalRow> {
        val builder = jdbc.sql(SELECT_CATEGORY_TOTALS)
            .param("workspaceId", workspaceId)
            .param("currency", currency)
            .param("kind", kind.name)
            .param("from", from)
            .param("until", until)
            .param("accountIds", accountIds.takeIf { it.isNotEmpty() }?.toTypedArray())
            .param("includeArchived", includeArchived)

        return builder
            .query { rs, _ ->
                CategoryTotalRow(
                    categoryId = rs.getObject("category_id", UUID::class.java),
                    parentId = rs.getObject("parent_id", UUID::class.java),
                    currency = rs.getString("currency"),
                    selfTotal = rs.getBigDecimal("self_total"),
                    day = rs.getObject("day", LocalDate::class.java),
                )
            }.list()
    }

    override fun getUsedCurrencies(): Set<String> = jdbc.sql(CALL_USED_CURRENCIES_FUNC)
        .query(String::class.java)
        .list()
        .filterNotNull()
        .toSet()

    private companion object {
        const val SELECT_FIRST_ACTIVITY_DATE = """
            WITH accounts AS (SELECT id
                              FROM t_accounts
                              WHERE workspace_id = :workspaceId
                                AND (:includeArchived OR NOT archived)
                                AND (CAST(:accountIds AS uuid[]) IS NULL 
                                    OR id = ANY (CAST(:accountIds AS uuid[]))))
            SELECT LEAST(
                       (SELECT MIN(fn_local_time(o.occurred_at, o.occurred_offset))
                            FROM t_operations o
                            WHERE o.workspace_id = :workspaceId AND o.account_id IN (SELECT id FROM accounts)),
                       (SELECT MIN(fn_local_time(b.occurred_at, b.occurred_offset))
                            FROM t_balance_anchors b
                            WHERE b.workspace_id = :workspaceId AND b.account_id IN (SELECT id FROM accounts))
                   )::date
        """

        const val SELECT_FIRST_OPERATION_DATE = """
            SELECT MIN(fn_local_time(o.occurred_at, o.occurred_offset))::date
            FROM t_operations o
                JOIN t_accounts a ON a.workspace_id = o.workspace_id AND a.id = o.account_id
            WHERE o.workspace_id = :workspaceId
              AND (:includeArchived OR NOT a.archived)
              AND (:includeTransfers OR o.kind <> 'TRANSFER')
              AND (CAST(:accountIds AS uuid[]) IS NULL OR a.id = ANY (CAST(:accountIds AS uuid[])))
              AND (CAST(:categoryIds AS uuid[]) IS NULL OR o.category_id = ANY (CAST(:categoryIds AS uuid[])))
              AND (CAST(:currency AS char(3)) IS NULL OR a.currency = CAST(:currency AS char(3)))
        """

        const val SELECT_BALANCE_SERIES = """
            SELECT bucket_start, currency, total
            FROM fn_balance_series(
                :workspaceId,
                :firstStart,
                :lastStart,
                CAST(:step AS interval),
                :to,
                CAST(:accountIds AS uuid[]),
                :includeArchived
        )
        """

        const val SELECT_BALANCE_CASHFLOW = """
            SELECT bucket_start, day, currency, income, expense, net, operations
            FROM fn_cashflow_series(
                :workspaceId,
                :firstStart,
                :lastStart,
                :unit,
                :until,
                CAST(:accountIds AS uuid[]),
                :includeArchived,
                :includeTransfers,
                CAST(:categoryIds AS uuid[])
            )
        """

        const val SELECT_CATEGORY_TOTALS = """
            SELECT category_id, parent_id, currency, self_total, day
            FROM fn_category_totals(
                :workspaceId,
                :kind,
                :from,
                :until,
                CAST(:accountIds AS uuid[]),
                CAST(:currency as char(3)),
                :includeArchived
            )
        """

        const val CALL_USED_CURRENCIES_FUNC = """
            SELECT fn_used_currencies()
        """
    }
}

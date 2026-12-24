package com.github.melancholic.fintrace.core.dao

import com.github.melancholic.fintrace.core.TestWorkspaces
import com.github.melancholic.fintrace.core.TestcontainersConfiguration
import com.github.melancholic.fintrace.core.dao.projection.AccountProjectionDAO
import com.github.melancholic.fintrace.core.dao.projection.BalanceAnchorProjectionDAO
import com.github.melancholic.fintrace.core.dao.projection.CategoryProjectionDAO
import com.github.melancholic.fintrace.core.dao.projection.OperationProjectionDAO
import com.github.melancholic.fintrace.core.domain.entity.OperationKind
import com.github.melancholic.fintrace.core.domain.projection.BalanceAnchorProjection
import com.github.melancholic.fintrace.core.domain.projection.OperationProjection
import com.github.melancholic.fintrace.core.domain.statistic.Granularity
import com.github.melancholic.fintrace.core.domain.statistic.StatisticBuckets
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.simple.JdbcClient
import java.math.BigDecimal
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.*
import kotlin.test.assertEquals

/**
 * `fn_balance_series` answers what `fn_balance_at_end_of` answers on each bucket's last day, the rows recorded at
 * different offsets included. The wallet holds every case where a row's instant and its local day disagree.
 */
@Import(TestcontainersConfiguration::class)
@SpringBootTest
class BalanceSeriesCrossCheckIntegrationTest(
    @Autowired private val statisticDAO: StatisticDAO,
    @Autowired private val jdbc: JdbcClient,
    @Autowired private val workspaceDAO: WorkspaceDAO,
    @Autowired private val usersDAO: UsersDAO,
    @Autowired private val accountDAO: AccountProjectionDAO,
    @Autowired private val categoryDAO: CategoryProjectionDAO,
    @Autowired private val operationDAO: OperationProjectionDAO,
    @Autowired private val anchorDAO: BalanceAnchorProjectionDAO,
) {

    private lateinit var workspaceId: UUID
    private lateinit var categoryId: UUID
    private lateinit var wallet: UUID
    private lateinit var card: UUID
    private lateinit var savings: UUID
    private lateinit var closed: UUID

    @BeforeEach
    fun seed() {
        TestWorkspaces.reset(jdbc)
        workspaceId = TestWorkspaces.create(workspaceDAO, usersDAO)
        categoryId = TestWorkspaces.seedCategory(categoryDAO, workspaceId)
        wallet = TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "wallet", currency = "EUR")
        card = TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "card", currency = "EUR")
        savings = TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "savings", currency = "USD")
        closed = TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "closed", currency = "EUR")

        operation(wallet, "2026-03-01T10:00:00Z", "100.0000")
        anchor(wallet, "2026-03-02T12:00:00Z", "1000.0000")
        operation(wallet, "2026-03-03T01:00:00+14:00", "7.0000") // before the anchor's instant, a day later
        operation(wallet, "2026-03-02T12:00:00Z", "3.0000") // at the anchor's instant
        operation(wallet, "2026-03-01T23:00:00-14:00", "11.0000") // after the anchor's instant, a day earlier
        operation(wallet, "2026-03-04T22:00:00Z", "13.0000")
        anchor(wallet, "2026-03-04T09:00:00-14:00", "700.0000")
        anchor(wallet, "2026-03-05T10:00:00+14:00", "900.0000") // never picked: outranked on its own day
        anchor(wallet, "2026-03-05T00:00:00Z", "500.0000", id = UUID.fromString("00000000-0000-7000-8000-00000000000a"))
        anchor(wallet, "2026-03-05T00:00:00Z", "600.0000", id = UUID.fromString("00000000-0000-7000-8000-00000000000b"))
        operation(wallet, "2026-03-06T09:00:00Z", "-50.0000")

        anchor(card, "2026-02-25T08:00:00+02:00", "250.0000")
        operation(card, "2026-03-03T23:30:00+09:00", "-40.0000")
        TestWorkspaces.seedTransferPair(
            operationDAO,
            workspaceId,
            sourceAccountId = card,
            targetAccountId = savings,
            sourceAmount = BigDecimal("90.0000"),
            targetAmount = BigDecimal("100.0000"),
            occurredAt = OffsetDateTime.parse("2026-03-10T00:15:00-05:00"),
        )
        anchor(savings, "2026-03-20T12:00:00-05:00", "180.0000")
        operation(savings, "2026-03-31T23:59:59-05:00", "20.0000")

        operation(closed, "2026-03-08T12:00:00+01:00", "75.0000")
        jdbc.sql("UPDATE t_accounts SET archived = true WHERE id = :id").param("id", closed).update()
    }

    @Test
    fun `the wallet's day-end balances follow each row's local day and each anchor's instant`() {
        val totals = statisticDAO.getBalanceSeries(
            workspaceId,
            StatisticBuckets.splitByBuckets(Granularity.DAY, LocalDate.parse("2026-02-28"), LocalDate.parse("2026-03-07")),
            LocalDate.parse("2026-03-07"),
            setOf(wallet),
            true,
        ).map { it.total }

        assertEquals(
            listOf("0", "111", "1011", "1011", "700", "600", "550", "550").map { BigDecimal(it).setScale(4) },
            totals,
        )
    }

    @Test
    fun `every bucket equals the day-end balances on its last day, for every granularity and selection`() {
        val selections = listOf(
            emptySet<UUID>() to true,
            emptySet<UUID>() to false,
            setOf(wallet) to true,
            setOf(card, savings) to true,
            setOf(card, closed) to false,
        )

        listOf(Granularity.DAY, Granularity.WEEK, Granularity.MONTH).forEach { granularity ->
            selections.forEach { (accountIds, includeArchived) ->
                val from = LocalDate.parse("2026-02-20")
                val to = LocalDate.parse("2026-04-10")
                val series = statisticDAO.getBalanceSeries(
                    workspaceId,
                    StatisticBuckets.splitByBuckets(granularity, from, to),
                    to,
                    accountIds,
                    includeArchived,
                )

                series.groupBy { it.start }.forEach { (start, rows) ->
                    val lastDay = minOf(start.plus(1, granularity.unit).minusDays(1), to)
                    assertEquals(
                        balancesAtEndOf(lastDay, accountIds, includeArchived),
                        rows.associate { it.currency to it.total },
                        "$granularity, $accountIds, includeArchived=$includeArchived, bucket $start",
                    )
                }
            }
        }
    }

    @Test
    fun `a selection matching no account answers zero in every bucket`() {
        val series = statisticDAO.getBalanceSeries(
            workspaceId,
            StatisticBuckets.splitByBuckets(Granularity.DAY, LocalDate.parse("2026-03-01"), LocalDate.parse("2026-03-07")),
            LocalDate.parse("2026-03-07"),
            setOf(UUID.randomUUID()),
            true,
        )

        assertEquals(7, series.size)
        series.forEach {
            assertEquals(null, it.currency)
            assertEquals(BigDecimal("0.0000"), it.total)
        }
    }

    private fun balancesAtEndOf(
        day: LocalDate,
        accountIds: Set<UUID>,
        includeArchived: Boolean,
    ): Map<String?, BigDecimal?> = jdbc.sql(
        """
        SELECT a.currency, SUM(fn_balance_at_end_of(a.workspace_id, a.id, :day))::numeric(19, 4) AS total
        FROM t_accounts a
        WHERE a.workspace_id = :workspaceId
          AND (:includeArchived OR NOT a.archived)
          AND (CAST(:accountIds AS uuid[]) IS NULL OR a.id = ANY (CAST(:accountIds AS uuid[])))
        GROUP BY a.currency
        """,
    )
        .param("day", day)
        .param("workspaceId", workspaceId)
        .param("includeArchived", includeArchived)
        .param("accountIds", accountIds.takeIf { it.isNotEmpty() }?.toTypedArray())
        .query { rs, _ -> rs.getString("currency") to rs.getBigDecimal("total") }
        .list()
        .toMap()

    private fun operation(
        account: UUID,
        occurredAt: String,
        amount: String,
    ) = operationDAO.create(
        OperationProjection(
            id = UUID.randomUUID(),
            workspaceId = workspaceId,
            amount = BigDecimal(amount),
            kind = if (amount.startsWith("-")) OperationKind.EXPENSE else OperationKind.INCOME,
            accountId = account,
            categoryId = categoryId,
            transferId = null,
            counterpartId = null,
            comment = null,
            externalRef = null,
            occurredAt = OffsetDateTime.parse(occurredAt),
            recordedAt = OffsetDateTime.parse(occurredAt).toInstant(),
        ),
    )

    private fun anchor(
        account: UUID,
        occurredAt: String,
        value: String,
        id: UUID = UUID.randomUUID(),
    ) = anchorDAO.create(
        BalanceAnchorProjection(
            id = id,
            workspaceId = workspaceId,
            accountId = account,
            value = BigDecimal(value),
            occurredAt = OffsetDateTime.parse(occurredAt),
            externalRef = null,
            recordedAt = OffsetDateTime.parse(occurredAt).toInstant(),
        ),
    )
}

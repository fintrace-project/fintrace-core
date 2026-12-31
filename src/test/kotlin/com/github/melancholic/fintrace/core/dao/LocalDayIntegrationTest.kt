package com.github.melancholic.fintrace.core.dao

import com.github.melancholic.fintrace.core.TestWorkspaces
import com.github.melancholic.fintrace.core.TestcontainersConfiguration
import com.github.melancholic.fintrace.core.dao.projection.AccountProjectionDAO
import com.github.melancholic.fintrace.core.dao.projection.BalanceAnchorProjectionDAO
import com.github.melancholic.fintrace.core.dao.projection.CategoryProjectionDAO
import com.github.melancholic.fintrace.core.dao.projection.OperationProjectionDAO
import com.github.melancholic.fintrace.core.domain.entity.CategoryKind
import com.github.melancholic.fintrace.core.domain.entity.FeedFilter
import com.github.melancholic.fintrace.core.domain.entity.FeedSeek
import com.github.melancholic.fintrace.core.domain.entity.OperationFeedItem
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
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.util.*
import kotlin.test.assertEquals

/**
 * Every row counts on its own local day, whatever the server's zone: an expense at 01:00 in Tokyo on the 15th is
 * the 14th in UTC, one at 23:59:59 two hours east of UTC is still the 15th, and an income at 00:30 in Tokyo on
 * the 16th came before that late expense by the instant.
 */
@Import(TestcontainersConfiguration::class)
@SpringBootTest
class LocalDayIntegrationTest(
    @Autowired private val statisticDAO: StatisticDAO,
    @Autowired private val balanceDAO: BalanceDAO,
    @Autowired private val feedDAO: FeedDAO,
    @Autowired private val jdbc: JdbcClient,
    @Autowired private val workspaceDAO: WorkspaceDAO,
    @Autowired private val usersDAO: UsersDAO,
    @Autowired private val accountDAO: AccountProjectionDAO,
    @Autowired private val categoryDAO: CategoryProjectionDAO,
    @Autowired private val operationDAO: OperationProjectionDAO,
    @Autowired private val anchorDAO: BalanceAnchorProjectionDAO,
) {

    private lateinit var workspaceId: UUID
    private lateinit var wallet: UUID
    private lateinit var categoryId: UUID
    private lateinit var lateEvening: UUID
    private lateinit var earlyMorning: UUID

    @BeforeEach
    fun seed() {
        TestWorkspaces.reset(jdbc)
        workspaceId = TestWorkspaces.create(workspaceDAO, usersDAO)
        wallet = TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "wallet", currency = "EUR")
        categoryId = TestWorkspaces.seedCategory(categoryDAO, workspaceId)

        anchor("2026-03-01T01:00:00+09:00", "100.0000")
        lateEvening = operation("2026-03-15T23:59:59+02:00", "-10.0000")
        earlyMorning = operation("2026-03-15T01:00:00+09:00", "-20.0000")
        operation("2026-03-16T00:30:00+09:00", "5.0000")
    }

    @Test
    fun `a local time is the instant moved by the offset, east forward and west back`() {
        assertEquals(LocalDateTime.parse("2026-03-15T23:59:59"), localTime("2026-03-15T21:59:59Z", 7200))
        assertEquals(LocalDateTime.parse("2026-03-15T16:59:59"), localTime("2026-03-15T21:59:59Z", -18000))
    }

    @Test
    fun `cashflow counts both expenses on the 15th and the income on the 16th`() {
        val days = cashflow(Granularity.DAY, "2026-03-14", "2026-03-16").associate { it.start to it }

        assertEquals(0L, days.getValue(LocalDate.parse("2026-03-14")).operations)
        assertEquals(BigDecimal("30.0000"), days.getValue(LocalDate.parse("2026-03-15")).expense)
        assertEquals(2L, days.getValue(LocalDate.parse("2026-03-15")).operations)
        assertEquals(BigDecimal("5.0000"), days.getValue(LocalDate.parse("2026-03-16")).income)
    }

    @Test
    fun `cashflow's day, which picks a rate and a weekday, is the local one`() {
        val days = cashflow(Granularity.MONTH, "2026-03-01", "2026-03-31").mapNotNull { it.day }

        assertEquals(listOf(LocalDate.parse("2026-03-15"), LocalDate.parse("2026-03-16")), days)
    }

    @Test
    fun `category totals for the 15th hold both expenses, on the 15th`() {
        val rows = statisticDAO.getCategoryTotals(
            workspaceId,
            null,
            CategoryKind.EXPENSE,
            LocalDateTime.parse("2026-03-15T00:00:00"),
            LocalDateTime.parse("2026-03-16T00:00:00"),
            emptySet(),
            true,
        ).filter { it.categoryId == categoryId }

        assertEquals(listOf(LocalDate.parse("2026-03-15") to BigDecimal("30.0000")), rows.map { it.day to it.selfTotal })
    }

    @Test
    fun `the balance series moves on the 15th and the 16th, not the 14th`() {
        val totals = statisticDAO.getBalanceSeries(
            workspaceId,
            StatisticBuckets.splitByBuckets(Granularity.DAY, LocalDate.parse("2026-03-14"), LocalDate.parse("2026-03-16")),
            LocalDate.parse("2026-03-16"),
            emptySet(),
            true,
        ).map { it.total }

        assertEquals(listOf(BigDecimal("100.0000"), BigDecimal("70.0000"), BigDecimal("75.0000")), totals)
    }

    @Test
    fun `a day's closing balance leaves out what happened earlier by the instant but on the next local day`() {
        // The income's instant, 15:30 UTC on the 15th, comes before the late-evening expense's
        assertEquals(BigDecimal("70.0000"), balanceDAO.getBalanceOf(workspaceId, wallet, LocalDate.parse("2026-03-15")))
        assertEquals(
            BigDecimal("75.0000"),
            balanceDAO.getBalanceOf(workspaceId, wallet, Instant.parse("2026-03-15T22:00:00Z")),
        )
    }

    @Test
    fun `an anchor counts from its own local day`() {
        // 01:00 in Tokyo on the 1st is the last day of February in UTC
        assertEquals(BigDecimal("0.0000"), balanceDAO.getBalanceOf(workspaceId, wallet, LocalDate.parse("2026-02-28")))
        assertEquals(BigDecimal("100.0000"), balanceDAO.getBalanceOf(workspaceId, wallet, LocalDate.parse("2026-03-01")))
        assertEquals(LocalDate.parse("2026-03-01"), statisticDAO.firstActivityDate(workspaceId, emptySet(), true))
    }

    @Test
    fun `the first operation's day is its local one`() {
        assertEquals(LocalDate.parse("2026-03-15"), statisticDAO.firstOperationDate(workspaceId, emptySet(), true, false))
    }

    @Test
    fun `the feed filtered to the 15th lists both expenses and nothing else`() {
        val filter = FeedFilter(
            workspaceId = workspaceId,
            from = LocalDateTime.parse("2026-03-15T00:00:00"),
            to = LocalDateTime.parse("2026-03-16T00:00:00"),
            types = emptySet(),
        )

        val ids = feedDAO.page(filter, FeedSeek.Newest, 10).map { (it as OperationFeedItem).id }.toSet()

        assertEquals(setOf(lateEvening, earlyMorning), ids)
    }

    private fun localTime(at: String, offset: Int): LocalDateTime = jdbc.sql("SELECT fn_local_time(CAST(:at AS timestamptz), :offset)")
        .param("at", at)
        .param("offset", offset)
        .query(LocalDateTime::class.java)
        .single()

    private fun cashflow(
        granularity: Granularity,
        from: String,
        to: String
    ) = statisticDAO.getCashflow(
        workspaceId,
        StatisticBuckets.splitByBuckets(granularity, LocalDate.parse(from), LocalDate.parse(to)),
        LocalDate.parse(to).plusDays(1).atStartOfDay(),
        emptySet(),
        true,
        false,
        emptySet(),
    )

    private fun operation(occurredAt: String, amount: String): UUID = operationDAO.create(
        OperationProjection(
            id = UUID.randomUUID(),
            workspaceId = workspaceId,
            amount = BigDecimal(amount),
            kind = if (amount.startsWith("-")) OperationKind.EXPENSE else OperationKind.INCOME,
            accountId = wallet,
            categoryId = categoryId,
            transferId = null,
            counterpartId = null,
            comment = null,
            externalRef = null,
            occurredAt = OffsetDateTime.parse(occurredAt),
            recordedAt = OffsetDateTime.parse(occurredAt).toInstant(),
        )
    )

    private fun anchor(occurredAt: String, value: String) = anchorDAO.create(
        BalanceAnchorProjection(
            id = UUID.randomUUID(),
            workspaceId = workspaceId,
            accountId = wallet,
            value = BigDecimal(value),
            occurredAt = OffsetDateTime.parse(occurredAt),
            externalRef = null,
            recordedAt = OffsetDateTime.parse(occurredAt).toInstant(),
        )
    )
}

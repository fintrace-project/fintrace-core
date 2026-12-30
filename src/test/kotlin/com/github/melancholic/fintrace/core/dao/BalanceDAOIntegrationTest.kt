package com.github.melancholic.fintrace.core.dao

import com.github.melancholic.fintrace.core.TestWorkspaces
import com.github.melancholic.fintrace.core.TestcontainersConfiguration
import com.github.melancholic.fintrace.core.atServerOffset
import com.github.melancholic.fintrace.core.dao.projection.AccountProjectionDAO
import com.github.melancholic.fintrace.core.dao.projection.BalanceAnchorProjectionDAO
import com.github.melancholic.fintrace.core.dao.projection.CategoryProjectionDAO
import com.github.melancholic.fintrace.core.dao.projection.OperationProjectionDAO
import com.github.melancholic.fintrace.core.domain.entity.OperationKind
import com.github.melancholic.fintrace.core.domain.projection.BalanceAnchorProjection
import com.github.melancholic.fintrace.core.domain.projection.OperationProjection
import com.github.melancholic.fintrace.core.domain.statistic.CurrencyBalance
import com.github.melancholic.fintrace.core.exception.NotFoundEntityException
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.simple.JdbcClient
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.*
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/**
 * The balance formula (1.24, 1.25), which lives in `fn_balance_of` and
 * `fn_unexplained_difference_of` rather than in Kotlin — so this is the only place it is checked
 * at all, and it needs a real Postgres.
 *
 * Rows are written straight to the projections: what is under test is the arithmetic over them,
 * not how they got there.
 */
@Import(TestcontainersConfiguration::class)
@SpringBootTest
class BalanceDAOIntegrationTest(
    @Autowired private val balanceDAO: BalanceDAO,
    @Autowired private val jdbc: JdbcClient,
    @Autowired private val workspaceDAO: WorkspaceDAO,
    @Autowired private val usersDAO: UsersDAO,
    @Autowired private val accountDAO: AccountProjectionDAO,
    @Autowired private val categoryDAO: CategoryProjectionDAO,
    @Autowired private val operationDAO: OperationProjectionDAO,
    @Autowired private val anchorDAO: BalanceAnchorProjectionDAO,
) {

    private lateinit var workspaceId: UUID
    private lateinit var accountId: UUID
    private lateinit var categoryId: UUID

    @BeforeEach
    fun clean() {
        TestWorkspaces.reset(jdbc)
        workspaceId = TestWorkspaces.create(workspaceDAO, usersDAO)
        accountId = TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "wallet")
        categoryId = TestWorkspaces.seedCategory(categoryDAO, workspaceId)
    }

    @Test
    fun `an account with nothing on it has a zero balance`() {
        // Zero, not null, and at the column's scale — a caller comparing BigDecimals cares.
        assertEquals(BigDecimal("0.0000"), balanceOf(MARCH_31))
    }

    @Test
    fun `with no anchor it is the sum of everything up to the date`() {
        operation(MARCH_01, "-300.0000")
        operation(MARCH_20, "-50.0000")

        assertEquals(BigDecimal("-350.0000"), balanceOf(MARCH_31))
    }

    @Test
    fun `operations after the as-of date are not counted`() {
        operation(MARCH_01, "-300.0000")
        operation(MARCH_20, "-50.0000")

        assertEquals(BigDecimal("-300.0000"), balanceOf(MARCH_10))
    }

    @Test
    fun `an anchor replaces everything before it`() {
        operation(MARCH_01, "-300.0000")
        anchor(MARCH_15, "1500.0000")
        operation(MARCH_20, "-50.0000")

        // §4.6: the anchor is an observed fact; only what happened after it is added.
        assertEquals(BigDecimal("1450.0000"), balanceOf(MARCH_31))
    }

    @Test
    fun `a date before the anchor is computed without it`() {
        operation(MARCH_01, "-300.0000")
        anchor(MARCH_15, "1500.0000")

        assertEquals(BigDecimal("-300.0000"), balanceOf(MARCH_10))
    }

    @Test
    fun `the latest anchor at or before the date wins`() {
        anchor(MARCH_01, "100.0000")
        anchor(MARCH_15, "1500.0000")

        assertEquals(BigDecimal("100.0000"), balanceOf(MARCH_10))
        assertEquals(BigDecimal("1500.0000"), balanceOf(MARCH_31))
    }

    @Test
    fun `a back-dated operation leaves the balance after the anchor untouched`() {
        operation(MARCH_01, "-300.0000")
        anchor(MARCH_15, "1500.0000")
        operation(MARCH_20, "-50.0000")
        val after = balanceOf(MARCH_31)
        val before = balanceOf(MARCH_12)

        operation(MARCH_10, "-200.0000")

        // The case the whole model exists for (§4.6): the anchor absorbs what is remembered later,
        // while the window before it moves — there really was less money then.
        assertEquals(after, balanceOf(MARCH_31))
        assertEquals(before.subtract(BigDecimal("200.0000")), balanceOf(MARCH_12))
    }

    @Test
    fun `transfer legs count towards the balance`() {
        // They move money, which is the one place this query differs from income/expense figures.
        operationDAO.create(
            leg(MARCH_05, BigDecimal("-120.0000"))
        )

        assertEquals(BigDecimal("-120.0000"), balanceOf(MARCH_31))
    }

    @Test
    fun `another workspace's rows are never counted`() {
        val other = TestWorkspaces.create(workspaceDAO, usersDAO, name = "other-workspace")
        operation(MARCH_01, "-300.0000")

        // The same account id read through another workspace must see nothing at all.
        assertEquals(BigDecimal("0.0000"), balanceDAO.getBalanceOf(other, accountId, MARCH_31.toLocalDate()))
    }

    @Test
    fun `the difference is what the anchor absorbed`() {
        anchor(FEBRUARY_01, "0.0000")
        operation(MARCH_01, "-300.0000")
        val id = anchor(MARCH_15, "1500.0000")

        // 1500 observed against -300 explained.
        assertEquals(BigDecimal("1800.0000"), balanceDAO.getUnexplainedDifference(workspaceId, id))
    }

    @Test
    fun `the difference is measured against the previous anchor, not itself`() {
        anchor(MARCH_01, "1000.0000")
        operation(MARCH_05, "-100.0000")
        val second = anchor(MARCH_15, "1500.0000")

        // 1500 − (1000 − 100): counting the anchor itself would make this zero forever.
        assertEquals(BigDecimal("600.0000"), balanceDAO.getUnexplainedDifference(workspaceId, second))
    }

    @Test
    fun `a back-dated operation shrinks the difference it explains`() {
        anchor(FEBRUARY_01, "0.0000")
        val id = anchor(MARCH_15, "1500.0000")
        val before = balanceDAO.getUnexplainedDifference(workspaceId, id)!!

        operation(MARCH_10, "200.0000")

        assertEquals(
            before.subtract(BigDecimal("200.0000")),
            balanceDAO.getUnexplainedDifference(workspaceId, id),
            "explaining part of the gap is what closes it",
        )
    }

    @Test
    fun `an operation at the anchor's own instant is not counted as explaining it`() {
        anchor(FEBRUARY_01, "0.0000")
        val at = MARCH_15
        operation(at, "-50.0000")
        val id = anchor(at, "1500.0000")

        // An anchor observes the state before anything sharing its instant.
        assertEquals(BigDecimal("1500.0000"), balanceDAO.getUnexplainedDifference(workspaceId, id))
    }

    @Test
    fun `a date means the end of that day`() {
        operation(MARCH_10, "-200.0000")

        // The off-by-a-day that matters: asking for the 10th must include the 10th's spending.
        assertEquals(
            BigDecimal("-200.0000"),
            balanceDAO.getBalanceOf(workspaceId, accountId, LocalDate.of(2026, 3, 10))
        )
        assertEquals(BigDecimal("0.0000"), balanceDAO.getBalanceOf(workspaceId, accountId, LocalDate.of(2026, 3, 9)))
    }

    @Test
    fun `an instant excludes anything stamped at exactly that instant`() {
        operation(MARCH_15, "-50.0000")

        // The bound is exclusive, which is what lets an anchor observe the state before anything
        // sharing its own instant.
        assertEquals(BigDecimal("0.0000"), balanceOf(MARCH_15))
        assertEquals(BigDecimal("-50.0000"), balanceOf(MARCH_20))
    }

    // ------------------------------------------------------------------ every account at once

    @Test
    fun `lists a balance for every account, including untouched ones`() {
        val savings = TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "savings", currency = "GBP")
        operation(MARCH_01, "-300.0000")

        val balances = balanceDAO.getBalancesByAccounts(workspaceId, LocalDate.of(2026, 3, 31), true)

        // The accounts table drives the rows: an account with no activity is 0, not missing.
        assertEquals(2, balances.size)
        assertEquals(BigDecimal("-300.0000"), balances.single { it.accountId == accountId }.balance)
        assertEquals(BigDecimal("0.0000"), balances.single { it.accountId == savings }.balance)
    }

    @Test
    fun `carries each account's own currency`() {
        TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "savings", currency = "GBP")

        val currencies = balanceDAO.getBalancesByAccounts(workspaceId, LocalDate.of(2026, 3, 31), true)
            .map { it.currency }.sorted()

        // §11.4: balances here are always in the account's own currency; conversion is elsewhere.
        assertEquals(listOf("EUR", "GBP"), currencies)
    }

    @Test
    fun `excludes archived accounts only when asked to`() {
        val closed = TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "closed")
        jdbc.sql("UPDATE t_accounts SET archived = true WHERE id = :id").param("id", closed).update()

        assertEquals(2, balanceDAO.getBalancesByAccounts(workspaceId, LocalDate.of(2026, 3, 31), true).size)
        assertEquals(1, balanceDAO.getBalancesByAccounts(workspaceId, LocalDate.of(2026, 3, 31), false).size)
    }

    @Test
    fun `lists no account from another workspace`() {
        val other = TestWorkspaces.create(workspaceDAO, usersDAO, name = "other-workspace")
        TestWorkspaces.seedAccount(accountDAO, other, name = "theirs")

        assertEquals(1, balanceDAO.getBalancesByAccounts(workspaceId, LocalDate.of(2026, 3, 31), true).size)
    }

    @Test
    fun `a listed balance agrees with the single-account one`() {
        operation(MARCH_01, "-300.0000")
        anchor(MARCH_15, "1500.0000")
        operation(MARCH_20, "-50.0000")
        val asOf = LocalDate.of(2026, 3, 31)

        assertEquals(
            balanceDAO.getBalanceOf(workspaceId, accountId, asOf),
            balanceDAO.getBalancesByAccounts(workspaceId, asOf, true).single().balance,
        )
    }

    // ------------------------------------------------------------------ every account, since a date

    @Test
    fun `an account has no change without since`() {
        operation(MARCH_01, "-300.0000")

        assertNull(balanceDAO.getBalancesByAccounts(workspaceId, LocalDate.of(2026, 3, 31), true).single().change)
    }

    @Test
    fun `an account's change is measured from the balance as the since day begins`() {
        operation(LocalDateTime.parse("2026-03-14T23:59:59"), "-300.0000")
        operation(LocalDateTime.parse("2026-03-15T00:00:00"), "-20.0000")
        operation(MARCH_20, "-50.0000")

        assertEquals(BigDecimal("-70.0000"), changesSinceMarch15().getValue(accountId))
    }

    @Test
    fun `an untouched account changed by zero`() {
        operation(MARCH_01, "-300.0000")

        assertEquals(BigDecimal("0.0000"), changesSinceMarch15().getValue(accountId))
    }

    @Test
    fun `a recorded balance counts in the change with the difference it corrected`() {
        operation(MARCH_01, "-300.0000")
        anchor(MARCH_20, "1000.0000")

        assertEquals(BigDecimal("1300.0000"), changesSinceMarch15().getValue(accountId))
    }

    @Test
    fun `an account opened after since changed by its whole balance`() {
        val savings = TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "savings", currency = "GBP")
        anchor(MARCH_20, "80.0000", account = savings)

        assertEquals(BigDecimal("80.0000"), changesSinceMarch15().getValue(savings))
    }

    @Test
    fun `a transfer moves both accounts' change`() {
        val savings = TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "savings", currency = "EUR")
        operationDAO.create(leg(MARCH_20, BigDecimal("-120.0000")))
        operationDAO.create(leg(MARCH_20, BigDecimal("120.0000"), account = savings))

        assertEquals(
            mapOf(accountId to BigDecimal("-120.0000"), savings to BigDecimal("120.0000")),
            changesSinceMarch15(),
        )
    }

    @Test
    fun `an archived account keeps its change`() {
        operation(MARCH_20, "-50.0000")
        jdbc.sql("UPDATE t_accounts SET archived = true WHERE id = :id").param("id", accountId).update()

        assertEquals(BigDecimal("-50.0000"), changesSinceMarch15().getValue(accountId))
    }

    @Test
    fun `the accounts' changes add up to their currency's`() {
        val card = TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "card", currency = "EUR")
        operation(MARCH_01, "-300.0000")
        anchor(MARCH_10, "75.5000", account = card)
        operation(MARCH_20, "-50.0000")
        anchor(MARCH_20, "100.0000", account = card)

        val currency = balanceDAO.getBalancesByCurrencies(
            workspaceId,
            LocalDate.of(2026, 3, 31),
            true,
            since = LocalDate.of(2026, 3, 15),
        ).single()

        assertEquals(currency.total - currency.startTotal!!, changesSinceMarch15().values.reduce(BigDecimal::add))
    }

    // ------------------------------------------------------------------ totals per currency

    @Test
    fun `sums the accounts that share a currency`() {
        val card = TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "card", currency = "EUR")
        operation(MARCH_01, "-300.0000")
        anchor(MARCH_05, "100.0000", account = card)

        val totals = balanceDAO.getBalancesByCurrencies(workspaceId, LocalDate.of(2026, 3, 31), true)

        assertEquals(listOf(CurrencyBalance("EUR", BigDecimal("-200.0000"), null)), totals)
    }

    @Test
    fun `lists a currency whose accounts hold nothing, as zero`() {
        TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "savings", currency = "GBP")

        val totals = balanceDAO.getBalancesByCurrencies(workspaceId, LocalDate.of(2026, 3, 31), true)

        // §11.4: every currency the accounts hold, so a chart's series never appears and vanishes.
        assertEquals(BigDecimal("0.0000"), totals.single { it.currency == "GBP" }.total)
    }

    @Test
    fun `orders the currencies by code`() {
        TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "dollars", currency = "USD")
        TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "dinars", currency = "RSD")
        TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "pounds", currency = "GBP")

        val currencies = balanceDAO.getBalancesByCurrencies(workspaceId, LocalDate.of(2026, 3, 31), true)
            .map { it.currency }

        assertEquals(listOf("EUR", "GBP", "RSD", "USD"), currencies)
    }

    @Test
    fun `a currency total agrees with the sum of its accounts' balances`() {
        val card = TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "card", currency = "EUR")
        operation(MARCH_01, "-300.0000")
        anchor(MARCH_15, "1500.0000")
        operation(MARCH_20, "-50.0000")
        anchor(MARCH_10, "75.5000", account = card)
        val asOf = LocalDate.of(2026, 3, 31)

        val perAccount = balanceDAO.getBalancesByAccounts(workspaceId, asOf, true)
            .map { it.balance }.reduce(BigDecimal::add)

        assertEquals(perAccount, balanceDAO.getBalancesByCurrencies(workspaceId, asOf, true).single().total)
    }

    @Test
    fun `a currency total is as of the end of the asOf day`() {
        operation(MARCH_20, "-50.0000")

        assertEquals(
            BigDecimal("0.0000"),
            balanceDAO.getBalancesByCurrencies(workspaceId, LocalDate.of(2026, 3, 19), true).single().total,
        )
        assertEquals(
            BigDecimal("-50.0000"),
            balanceDAO.getBalancesByCurrencies(workspaceId, LocalDate.of(2026, 3, 20), true).single().total,
        )
    }

    @Test
    fun `leaves archived accounts out of a currency total only when asked to`() {
        val closed = TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "closed", currency = "EUR")
        anchor(MARCH_05, "40.0000", account = closed)
        jdbc.sql("UPDATE t_accounts SET archived = true WHERE id = :id").param("id", closed).update()
        val asOf = LocalDate.of(2026, 3, 31)

        assertEquals(BigDecimal("40.0000"), balanceDAO.getBalancesByCurrencies(workspaceId, asOf, true).single().total)
        assertEquals(BigDecimal("0.0000"), balanceDAO.getBalancesByCurrencies(workspaceId, asOf, false).single().total)
    }

    @Test
    fun `leaves out a currency held only by archived accounts when they are excluded`() {
        val closed = TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "closed", currency = "GBP")
        jdbc.sql("UPDATE t_accounts SET archived = true WHERE id = :id").param("id", closed).update()

        val currencies = balanceDAO.getBalancesByCurrencies(workspaceId, LocalDate.of(2026, 3, 31), false)
            .map { it.currency }

        assertEquals(listOf("EUR"), currencies)
    }

    @Test
    fun `adds nothing from another workspace to a currency total`() {
        val other = TestWorkspaces.create(workspaceDAO, usersDAO, name = "other-workspace")
        val theirs = TestWorkspaces.seedAccount(accountDAO, other, name = "theirs", currency = "EUR")
        anchor(MARCH_05, "999.0000", account = theirs, workspace = other)

        assertEquals(
            listOf(CurrencyBalance("EUR", BigDecimal("0.0000"), null)),
            balanceDAO.getBalancesByCurrencies(workspaceId, LocalDate.of(2026, 3, 31), true),
        )
    }

    @Test
    fun `a workspace with no accounts has no currency totals`() {
        val empty = TestWorkspaces.create(workspaceDAO, usersDAO, name = "empty-workspace")

        assertEquals(emptyList(), balanceDAO.getBalancesByCurrencies(empty, LocalDate.of(2026, 3, 31), true))
    }

    // ------------------------------------------------------------------ totals per currency, since a date

    @Test
    fun `has no start total without since`() {
        operation(MARCH_01, "-300.0000")

        assertNull(balanceDAO.getBalancesByCurrencies(workspaceId, LocalDate.of(2026, 3, 31), true).single().startTotal)
    }

    @Test
    fun `the start total is the balance as the since day begins`() {
        operation(MARCH_01, "-300.0000")
        operation(LocalDateTime.parse("2026-03-15T00:00:00"), "-20.0000")
        operation(MARCH_20, "-50.0000")

        val row = balanceDAO.getBalancesByCurrencies(
            workspaceId,
            LocalDate.of(2026, 3, 31),
            true,
            since = LocalDate.of(2026, 3, 15)
        ).single()

        assertEquals(BigDecimal("-370.0000"), row.total)
        assertEquals(BigDecimal("-300.0000"), row.startTotal)
    }

    @Test
    fun `an anchor after since moves the total, not the start total`() {
        operation(MARCH_01, "-300.0000")
        anchor(MARCH_20, "1000.0000")

        val row = balanceDAO.getBalancesByCurrencies(
            workspaceId,
            LocalDate.of(2026, 3, 31),
            true,
            since = LocalDate.of(2026, 3, 15)
        ).single()

        assertEquals(BigDecimal("1000.0000"), row.total)
        assertEquals(BigDecimal("-300.0000"), row.startTotal)
    }

    @Test
    fun `a currency first held after since starts from zero`() {
        val pounds = TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "pounds", currency = "GBP")
        anchor(MARCH_20, "80.0000", account = pounds)

        val row = balanceDAO.getBalancesByCurrencies(
            workspaceId,
            LocalDate.of(2026, 3, 31),
            true,
            since = LocalDate.of(2026, 3, 15)
        ).single { it.currency == "GBP" }

        assertEquals(BigDecimal("80.0000"), row.total)
        assertEquals(BigDecimal("0.0000"), row.startTotal)
    }

    @Test
    fun `a currency emptied since still has its start total`() {
        anchor(MARCH_05, "500.0000")
        anchor(MARCH_20, "0.0000")

        val row = balanceDAO.getBalancesByCurrencies(
            workspaceId,
            LocalDate.of(2026, 3, 31),
            true,
            since = LocalDate.of(2026, 3, 15)
        ).single()

        assertEquals(BigDecimal("0.0000"), row.total)
        assertEquals(BigDecimal("500.0000"), row.startTotal)
    }

    @Test
    fun `computes several differences in one call, keyed by anchor`() {
        operation(MARCH_01, "-300.0000")
        val first = anchor(MARCH_10, "1000.0000")
        operation(MARCH_12, "-100.0000")
        val second = anchor(MARCH_15, "1500.0000")

        val differences = balanceDAO.getUnexplainedDifference(workspaceId, setOf(first, second))

        // Keyed per anchor, not collapsed: 1000 − (−300) against the operations alone, then 1500 − (1000 − 100).
        assertEquals(
            mapOf(first to BigDecimal("1300.0000"), second to BigDecimal("600.0000")),
            differences,
        )
    }

    @Test
    fun `a first anchor is measured against the operations before it`() {
        operation(MARCH_01, "-300.0000")
        val id = anchor(MARCH_15, "1500.0000")

        // §4.6: with no anchor before it, the balance it observes against is the operations' alone.
        assertEquals(BigDecimal("1800.0000"), balanceDAO.getUnexplainedDifference(workspaceId, id))
    }

    @Test
    fun `an opening anchor has no difference, not its whole value`() {
        val id = anchor(MARCH_15, "1500.0000")

        // §4.6: nothing before it at all. Zero would claim the books were checked and agreed; null is not
        // "no such anchor" either.
        assertNull(balanceDAO.getUnexplainedDifference(workspaceId, id))
    }

    @Test
    fun `an operation at an opening anchor's own instant leaves it an opening one`() {
        val at = MARCH_15
        operation(at, "-50.0000")
        val id = anchor(at, "1500.0000")

        // Inside the anchor, not before it: the same exclusive bound as the balance's.
        assertNull(balanceDAO.getUnexplainedDifference(workspaceId, id))
    }

    @Test
    fun `a back-dated operation before an opening anchor gives it a difference`() {
        val id = anchor(MARCH_15, "1500.0000")
        assertNull(balanceDAO.getUnexplainedDifference(workspaceId, id))

        operation(MARCH_01, "-300.0000")

        // §4.6's accepted consequence: the account's pre-history, which the opening balance had absorbed.
        assertEquals(BigDecimal("1800.0000"), balanceDAO.getUnexplainedDifference(workspaceId, id))
    }

    @Test
    fun `operations before a first anchor count by being there, not by their sum`() {
        operation(MARCH_01, "100.0000")
        operation(MARCH_05, "-100.0000")
        val id = anchor(MARCH_15, "1500.0000")

        // Books were kept, so it is measured against them — a sum of zero is no opening balance.
        assertEquals(BigDecimal("1500.0000"), balanceDAO.getUnexplainedDifference(workspaceId, id))
    }

    @Test
    fun `a transfer leg before a first anchor is measured against too`() {
        operationDAO.create(leg(MARCH_05, BigDecimal("-120.0000")))
        val id = anchor(MARCH_15, "-120.0000")

        // Money moved in by a transfer is as much a part of the books as an operation.
        assertEquals(BigDecimal("0.0000"), balanceDAO.getUnexplainedDifference(workspaceId, id))
    }

    @Test
    fun `an unknown anchor is not found, unlike an opening one`() {
        assertFailsWith<NotFoundEntityException> { balanceDAO.getUnexplainedDifference(workspaceId, UUID.randomUUID()) }
    }

    @Test
    fun `leaves unknown and foreign anchors out of a batch`() {
        val known = anchor(MARCH_15, "1500.0000")
        val other = TestWorkspaces.create(workspaceDAO, usersDAO, name = "other-workspace")

        val differences = balanceDAO.getUnexplainedDifference(other, setOf(known, UUID.randomUUID()))

        assertEquals(emptyMap(), differences, "an anchor read through another workspace does not resolve")
    }

    @Test
    fun `an empty batch asks the database nothing`() {
        assertEquals(emptyMap(), balanceDAO.getUnexplainedDifference(workspaceId, emptySet()))
    }

    @Test
    fun `an unknown single anchor is reported as missing`() {
        assertFailsWith<NotFoundEntityException> {
            balanceDAO.getUnexplainedDifference(workspaceId, UUID.randomUUID())
        }
    }

    private fun balanceOf(before: LocalDateTime) = balanceDAO.getBalanceOf(workspaceId, accountId, before.atServerOffset().toInstant())

    private fun changesSinceMarch15(): Map<UUID, BigDecimal> = balanceDAO
        .getBalancesByAccounts(workspaceId, LocalDate.of(2026, 3, 31), true, since = LocalDate.of(2026, 3, 15))
        .associate { it.accountId to it.change!! }

    private fun operation(occurredAt: LocalDateTime, amount: String): UUID = operationDAO.create(
        OperationProjection(
            id = UUID.randomUUID(),
            workspaceId = workspaceId,
            amount = BigDecimal(amount),
            kind = if (amount.startsWith("-")) OperationKind.EXPENSE else OperationKind.INCOME,
            accountId = accountId,
            categoryId = categoryId,
            transferId = null,
            counterpartId = null,
            comment = null,
            externalRef = null,
            occurredAt = occurredAt.atServerOffset(),
            recordedAt = occurredAt.toInstant(ZoneOffset.UTC),
        )
    )

    private fun leg(
        occurredAt: LocalDateTime,
        amount: BigDecimal,
        account: UUID = accountId,
    ) = OperationProjection(
        id = UUID.randomUUID(),
        workspaceId = workspaceId,
        amount = amount,
        kind = OperationKind.TRANSFER,
        accountId = account,
        categoryId = null,
        transferId = UUID.randomUUID(),
        counterpartId = UUID.randomUUID(),
        comment = null,
        externalRef = null,
        occurredAt = occurredAt.atServerOffset(),
        recordedAt = occurredAt.toInstant(ZoneOffset.UTC),
    )

    private fun anchor(
        occurredAt: LocalDateTime,
        value: String,
        account: UUID = accountId,
        workspace: UUID = workspaceId,
    ): UUID = anchorDAO.create(
        BalanceAnchorProjection(
            id = UUID.randomUUID(),
            workspaceId = workspace,
            accountId = account,
            value = BigDecimal(value),
            occurredAt = occurredAt.atServerOffset(),
            externalRef = null,
            recordedAt = occurredAt.toInstant(ZoneOffset.UTC),
        )
    )

    private companion object {
        val FEBRUARY_01: LocalDateTime = LocalDateTime.parse("2026-02-01T10:00:00")
        val MARCH_01: LocalDateTime = LocalDateTime.parse("2026-03-01T10:00:00")
        val MARCH_05: LocalDateTime = LocalDateTime.parse("2026-03-05T10:00:00")
        val MARCH_10: LocalDateTime = LocalDateTime.parse("2026-03-10T10:00:00")
        val MARCH_12: LocalDateTime = LocalDateTime.parse("2026-03-12T10:00:00")
        val MARCH_15: LocalDateTime = LocalDateTime.parse("2026-03-15T10:00:00")
        val MARCH_20: LocalDateTime = LocalDateTime.parse("2026-03-20T10:00:00")
        val MARCH_31: LocalDateTime = LocalDateTime.parse("2026-03-31T23:59:00")
    }
}

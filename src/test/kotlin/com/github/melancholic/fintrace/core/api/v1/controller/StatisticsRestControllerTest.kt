package com.github.melancholic.fintrace.core.api.v1.controller

import com.github.melancholic.fintrace.core.TestRates
import com.github.melancholic.fintrace.core.TestWorkspaces
import com.github.melancholic.fintrace.core.TestcontainersConfiguration
import com.github.melancholic.fintrace.core.atServerOffset
import com.github.melancholic.fintrace.core.dao.UsersDAO
import com.github.melancholic.fintrace.core.dao.WorkspaceDAO
import com.github.melancholic.fintrace.core.dao.projection.AccountProjectionDAO
import com.github.melancholic.fintrace.core.dao.projection.BalanceAnchorProjectionDAO
import com.github.melancholic.fintrace.core.dao.projection.CategoryProjectionDAO
import com.github.melancholic.fintrace.core.dao.projection.OperationProjectionDAO
import com.github.melancholic.fintrace.core.domain.entity.OperationKind
import com.github.melancholic.fintrace.core.domain.projection.BalanceAnchorProjection
import com.github.melancholic.fintrace.core.domain.projection.OperationProjection
import com.github.melancholic.fintrace.core.getInCallerZone
import org.hamcrest.Matchers.closeTo
import org.hamcrest.Matchers.contains
import org.hamcrest.Matchers.hasKey
import org.hamcrest.Matchers.nullValue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.math.BigDecimal
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.util.*

/**
 * `GET /statistics/balances/accounts` (1.24) — §11.4's endpoint arriving early, because M1 ends
 * with "read balances" and the alternative is a throwaway route under the account.
 */
@Import(TestcontainersConfiguration::class)
@SpringBootTest
@AutoConfigureMockMvc
class StatisticsRestControllerTest(
    @Autowired private val mvc: MockMvc,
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

    private val balancesPath get() = "/api/v1/workspaces/$workspaceId/statistics/balances/accounts"
    private val currenciesPath get() = "/api/v1/workspaces/$workspaceId/statistics/balances/currencies"

    @BeforeEach
    fun clean() {
        TestWorkspaces.reset(jdbc)
        workspaceId = TestWorkspaces.create(workspaceDAO, usersDAO)
        accountId = TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "wallet", currency = "EUR")
        categoryId = TestWorkspaces.seedCategory(categoryDAO, workspaceId)
    }

    @Test
    fun `answers with a balance per account, in each account's own currency`() {
        TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "savings", currency = "GBP")
        operation(MARCH_01, "-300.0000")

        mvc.perform(getInCallerZone(balancesPath).with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.balances.length()").value(2))
            .andExpect(jsonPath("$.balances[?(@.accountId=='$accountId')].balance").value(-300.0000))
            .andExpect(jsonPath("$.balances[?(@.accountId=='$accountId')].currency").value("EUR"))
    }

    @Test
    fun `echoes the asOf the account balances are for`() {
        mvc.perform(getInCallerZone("$balancesPath?asOf=2026-03-31").with(user(USER)))
            .andExpect(jsonPath("$.asOf").value("2026-03-31"))
    }

    @Test
    fun `an anchor replaces everything before it`() {
        operation(MARCH_01, "-300.0000")
        anchor(MARCH_15, "1500.0000")
        operation(MARCH_20, "-50.0000")

        mvc.perform(getInCallerZone("$balancesPath?asOf=2026-03-31").with(user(USER)))
            .andExpect(jsonPath("$.balances[0].balance").value(1450.0000))
    }

    @Test
    fun `asOf includes the whole of that day`() {
        operation(MARCH_10, "-200.0000")

        mvc.perform(getInCallerZone("$balancesPath?asOf=2026-03-10").with(user(USER)))
            .andExpect(jsonPath("$.balances[0].balance").value(-200.0000))
        mvc.perform(getInCallerZone("$balancesPath?asOf=2026-03-09").with(user(USER)))
            .andExpect(jsonPath("$.balances[0].balance").value(0))
    }

    @Test
    fun `archived accounts stay in the report by default`() {
        val closed = TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "closed")
        jdbc.sql("UPDATE t_accounts SET archived = true WHERE id = :id").param("id", closed).update()

        // §11.4: `includeArchived` defaults to true here — the opposite of the accounts listing,
        // because a report that silently drops a closed account misstates the totals.
        mvc.perform(getInCallerZone(balancesPath).with(user(USER)))
            .andExpect(jsonPath("$.balances.length()").value(2))

        mvc.perform(getInCallerZone("$balancesPath?includeArchived=false").with(user(USER)))
            .andExpect(jsonPath("$.balances.length()").value(1))
    }

    @Test
    fun `reads nothing from another workspace`() {
        val other = TestWorkspaces.create(workspaceDAO, usersDAO, name = "other-workspace")
        TestWorkspaces.seedAccount(accountDAO, other, name = "theirs")

        mvc.perform(getInCallerZone(balancesPath).with(user(USER)))
            .andExpect(jsonPath("$.balances.length()").value(1))
    }

    @Test
    fun `without asOf the balance is as of the end of today`() {
        operation(OffsetDateTime.now().minusMinutes(1), "-10.0000")
        operation(OffsetDateTime.now().plusDays(1), "-99.0000")

        // Today's spending is in, tomorrow's is not.
        mvc.perform(getInCallerZone(balancesPath).with(user(USER)))
            .andExpect(jsonPath("$.balances[0].balance").value(-10.0000))
    }

    @Test
    fun `answers not found for a workspace the caller cannot reach`() {
        mvc.perform(getInCallerZone("/api/v1/workspaces/${UUID.randomUUID()}/statistics/balances/accounts").with(user(USER)))
            .andExpect(status().isNotFound)
    }

    @Test
    fun `rejects a malformed asOf`() {
        mvc.perform(getInCallerZone("$balancesPath?asOf=not-a-date").with(user(USER)))
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `rejects a malformed includeArchived`() {
        mvc.perform(getInCallerZone("$balancesPath?includeArchived=maybe").with(user(USER)))
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `rejects an unauthenticated read`() {
        mvc.perform(getInCallerZone(balancesPath)).andExpect(status().isUnauthorized)
    }

    @Test
    fun `since adds each account's change`() {
        anchor(MARCH_01, "200.0000")
        operation(MARCH_20, "-50.0000")

        mvc.perform(getInCallerZone("$balancesPath?asOf=2026-03-31&since=2026-03-15").with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.balances[0].balance").value(150.0))
            .andExpect(jsonPath("$.balances[0].change").value(-50.0))
    }

    @Test
    fun `without since an account has no change in the response`() {
        anchor(MARCH_01, "200.0000")

        mvc.perform(getInCallerZone("$balancesPath?asOf=2026-03-31").with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.balances[0].change").doesNotExist())
    }

    @Test
    fun `account balances take since on the asOf day, and refuse it after`() {
        operation(MARCH_15, "-20.0000")

        mvc.perform(getInCallerZone("$balancesPath?asOf=2026-03-15&since=2026-03-15").with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.balances[0].change").value(-20.0))
        mvc.perform(getInCallerZone("$balancesPath?asOf=2026-03-15&since=2026-03-16").with(user(USER)))
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `rejects a malformed since on account balances`() {
        mvc.perform(getInCallerZone("$balancesPath?since=not-a-date").with(user(USER)))
            .andExpect(status().isBadRequest)
    }

    // ------------------------------------------------------------------ GET /balances/currencies (3.3)

    @Test
    fun `answers a total per currency, ordered by code`() {
        TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "savings", currency = "GBP")
        operation(MARCH_01, "-300.0000")

        mvc.perform(getInCallerZone("$currenciesPath?asOf=2026-03-31").with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.totals.byCurrency.length()").value(2))
            .andExpect(jsonPath("$.totals.byCurrency[0].currency").value("EUR"))
            .andExpect(jsonPath("$.totals.byCurrency[0].total").value(-300.0000))
            .andExpect(jsonPath("$.totals.byCurrency[1].currency").value("GBP"))
            .andExpect(jsonPath("$.totals.byCurrency[1].total").value(0))
    }

    // ------------------------------------------------------------------ change since a date (3.15)

    @Test
    fun `since adds each currency's change and its ratio, converted too`() {
        anchor(MARCH_01, "200.0000")
        operation(MARCH_20, "-50.0000")

        mvc.perform(getInCallerZone("$currenciesPath?asOf=2026-03-31&since=2026-03-15&targetCurrency=EUR").with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.totals.byCurrency[0].change").value(-50.0))
            .andExpect(jsonPath("$.totals.byCurrency[0].changeRatio").value(-0.25))
            .andExpect(jsonPath("$.totals.converted.change").value(closeTo(-50.0, EPSILON), Double::class.java))
            .andExpect(jsonPath("$.totals.converted.changeRatio").value(closeTo(-0.25, EPSILON), Double::class.java))
    }

    @Test
    fun `without since there is no change in the response`() {
        anchor(MARCH_01, "200.0000")

        mvc.perform(getInCallerZone("$currenciesPath?asOf=2026-03-31&targetCurrency=EUR").with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.totals.byCurrency[0].change").doesNotExist())
            .andExpect(jsonPath("$.totals.byCurrency[0].changeRatio").doesNotExist())
            .andExpect(jsonPath("$.totals.converted.change").doesNotExist())
            .andExpect(jsonPath("$.totals.converted.changeRatio").doesNotExist())
    }

    @Test
    fun `since after asOf is 400`() {
        mvc.perform(getInCallerZone("$currenciesPath?asOf=2026-03-15&since=2026-03-31").with(user(USER)))
            .andExpect(status().isBadRequest)
    }

    // ------------------------------------------------------------------ converted (3.10, 3.11)

    @Test
    fun `balances in RSD and USD convert to EUR at asOf`() {
        val usd = TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "dollars", currency = "USD")
        val rsd = TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "dinars", currency = "RSD")
        anchor(MARCH_15, "1000.0000")
        anchor(MARCH_15, "220.0000", usd)
        anchor(MARCH_15, "-11700.0000", rsd)

        mvc.perform(getInCallerZone("$currenciesPath?asOf=2026-03-31&targetCurrency=EUR").with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.totals.converted.currency").value("EUR"))
            .andExpect(jsonPath("$.totals.converted.total").value(closeTo(1100.0, EPSILON), Double::class.java))
            .andExpect(jsonPath("$.totals.converted.coveredCurrencies").value(contains("EUR", "RSD", "USD")))
            .andExpect(jsonPath("$.totals.converted.ratesAsOf").value(TestRates.USD_DATE.toString()))
            .andExpect(jsonPath("$.totals.converted.byCurrency[0].currency").value("EUR"))
            .andExpect(jsonPath("$.totals.converted.byCurrency[0].rate").value(closeTo(1.0, EPSILON), Double::class.java))
            .andExpect(jsonPath("$.totals.converted.byCurrency[0].total").value(closeTo(1000.0, EPSILON), Double::class.java))
            .andExpect(jsonPath("$.totals.converted.byCurrency[0].share").value(closeTo(0.9091, EPSILON), Double::class.java))
            .andExpect(jsonPath("$.totals.converted.byCurrency[1].currency").value("RSD"))
            .andExpect(jsonPath("$.totals.converted.byCurrency[1].rate").value(closeTo(1 / 117.0, EPSILON), Double::class.java))
            .andExpect(jsonPath("$.totals.converted.byCurrency[1].total").value(closeTo(-100.0, EPSILON), Double::class.java))
            .andExpect(jsonPath("$.totals.converted.byCurrency[1].share").value(closeTo(-0.0909, EPSILON), Double::class.java))
            .andExpect(jsonPath("$.totals.converted.byCurrency[2].currency").value("USD"))
            .andExpect(jsonPath("$.totals.converted.byCurrency[2].rate").value(closeTo(1 / 1.10, EPSILON), Double::class.java))
            .andExpect(jsonPath("$.totals.converted.byCurrency[2].total").value(closeTo(200.0, EPSILON), Double::class.java))
            .andExpect(jsonPath("$.totals.converted.byCurrency[2].share").value(closeTo(0.1818, EPSILON), Double::class.java))
    }

    @Test
    fun `an omitted targetCurrency is the workspace default`() {
        jdbc.sql("UPDATE t_workspaces SET default_currency = 'USD' WHERE id = :id").param("id", workspaceId).update()
        anchor(MARCH_15, "100.0000")

        mvc.perform(getInCallerZone("$currenciesPath?asOf=2026-03-31").with(user(USER)))
            .andExpect(jsonPath("$.totals.converted.currency").value("USD"))
            .andExpect(jsonPath("$.totals.converted.total").value(closeTo(110.0, EPSILON), Double::class.java))
    }

    @Test
    fun `a currency without rates is in byCurrency but not covered`() {
        val gbp = TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "pounds", currency = "GBP")
        anchor(MARCH_15, "100.0000")
        anchor(MARCH_15, "50.0000", gbp)

        mvc.perform(getInCallerZone("$currenciesPath?asOf=2026-03-31&targetCurrency=EUR").with(user(USER)))
            .andExpect(jsonPath("$.totals.byCurrency[*].currency").value(contains("EUR", "GBP")))
            .andExpect(jsonPath("$.totals.converted.coveredCurrencies").value(contains("EUR")))
            .andExpect(jsonPath("$.totals.converted.byCurrency.length()").value(1))
            .andExpect(jsonPath("$.totals.converted.total").value(closeTo(100.0, EPSILON), Double::class.java))
    }

    @Test
    fun `nothing convertible answers converted as null`() {
        TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "pounds", currency = "GBP")
        jdbc.sql("UPDATE t_accounts SET archived = true WHERE id = :id").param("id", accountId).update()

        mvc.perform(getInCallerZone("$currenciesPath?asOf=2026-03-31&targetCurrency=EUR&includeArchived=false").with(user(USER)))
            .andExpect(jsonPath("$.totals.byCurrency[0].currency").value("GBP"))
            .andExpect(jsonPath("$.totals", hasKey("converted")))
            .andExpect(jsonPath("$.totals.converted").value(nullValue()))
    }

    @Test
    fun `an unknown or technical targetCurrency is 400 naming targetCurrency`() {
        listOf("ABC", "XTS").forEach {
            mvc.perform(getInCallerZone("$currenciesPath?targetCurrency=$it").with(user(USER)))
                .andExpect(status().isBadRequest)
                .andExpect(jsonPath("$.errors[0].field").value("targetCurrency"))
        }
    }

    @Test
    fun `a target without rates converts only itself`() {
        val gbp = TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "pounds", currency = "GBP")
        anchor(MARCH_15, "100.0000")
        anchor(MARCH_15, "50.0000", gbp)

        mvc.perform(getInCallerZone("$currenciesPath?asOf=2026-03-31&targetCurrency=GBP").with(user(USER)))
            .andExpect(jsonPath("$.totals.converted.coveredCurrencies").value(contains("GBP")))
            .andExpect(jsonPath("$.totals.converted.total").value(closeTo(50.0, EPSILON), Double::class.java))
            .andExpect(jsonPath("$.totals.converted.ratesAsOf").value("2026-03-31"))
    }

    @Test
    fun `targetCurrency=usd is 400 naming targetCurrency`() {
        mvc.perform(getInCallerZone("$currenciesPath?targetCurrency=usd").with(user(USER)))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("targetCurrency"))
    }

    @Test
    fun `echoes the asOf it answered for`() {
        // §11.4: statistics answer objects carrying their bounds beside the data.
        mvc.perform(getInCallerZone("$currenciesPath?asOf=2026-03-31").with(user(USER)))
            .andExpect(jsonPath("$.asOf").value("2026-03-31"))
    }

    @Test
    fun `a currency total includes the whole of the asOf day`() {
        operation(MARCH_10, "-200.0000")

        mvc.perform(getInCallerZone("$currenciesPath?asOf=2026-03-10").with(user(USER)))
            .andExpect(jsonPath("$.totals.byCurrency[0].total").value(-200.0000))
        mvc.perform(getInCallerZone("$currenciesPath?asOf=2026-03-09").with(user(USER)))
            .andExpect(jsonPath("$.totals.byCurrency[0].total").value(0))
    }

    @Test
    fun `archived accounts stay in the currency totals by default`() {
        val closed = TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "closed", currency = "GBP")
        jdbc.sql("UPDATE t_accounts SET archived = true WHERE id = :id").param("id", closed).update()

        // §11.4's parameter, named as on /balances/accounts.
        mvc.perform(getInCallerZone(currenciesPath).with(user(USER)))
            .andExpect(jsonPath("$.totals.byCurrency.length()").value(2))
        mvc.perform(getInCallerZone("$currenciesPath?includeArchived=false").with(user(USER)))
            .andExpect(jsonPath("$.totals.byCurrency.length()").value(1))
    }

    @Test
    fun `adds nothing from another workspace to the currency totals`() {
        val other = TestWorkspaces.create(workspaceDAO, usersDAO, name = "other-workspace")
        TestWorkspaces.seedAccount(accountDAO, other, name = "theirs", currency = "USD")

        mvc.perform(getInCallerZone(currenciesPath).with(user(USER)))
            .andExpect(jsonPath("$.totals.byCurrency.length()").value(1))
            .andExpect(jsonPath("$.totals.byCurrency[0].currency").value("EUR"))
    }

    @Test
    fun `answers not found for currency totals of a workspace the caller cannot reach`() {
        mvc.perform(getInCallerZone("/api/v1/workspaces/${UUID.randomUUID()}/statistics/balances/currencies").with(user(USER)))
            .andExpect(status().isNotFound)
    }

    @Test
    fun `rejects a malformed asOf for currency totals`() {
        mvc.perform(getInCallerZone("$currenciesPath?asOf=not-a-date").with(user(USER)))
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `rejects an unauthenticated read of currency totals`() {
        mvc.perform(getInCallerZone(currenciesPath)).andExpect(status().isUnauthorized)
    }

    private fun operation(occurredAt: OffsetDateTime, amount: String) = operationDAO.create(
        OperationProjection(
            id = UUID.randomUUID(),
            workspaceId = workspaceId,
            amount = BigDecimal(amount),
            kind = OperationKind.EXPENSE,
            accountId = accountId,
            categoryId = categoryId,
            transferId = null,
            counterpartId = null,
            comment = null,
            externalRef = null,
            occurredAt = occurredAt,
            recordedAt = occurredAt.toInstant(),
        )
    )

    private fun anchor(
        occurredAt: OffsetDateTime,
        value: String,
        account: UUID = accountId
    ) = anchorDAO.create(
        BalanceAnchorProjection(
            id = UUID.randomUUID(),
            workspaceId = workspaceId,
            accountId = account,
            value = BigDecimal(value),
            occurredAt = occurredAt,
            externalRef = null,
            recordedAt = occurredAt.toInstant(),
        )
    )

    private companion object {
        val USER = TestWorkspaces.TEST_SUBJECT
        const val EPSILON = 1e-9
        val MARCH_01: OffsetDateTime = LocalDateTime.parse("2026-03-01T10:00:00").atServerOffset()
        val MARCH_10: OffsetDateTime = LocalDateTime.parse("2026-03-10T10:00:00").atServerOffset()
        val MARCH_15: OffsetDateTime = LocalDateTime.parse("2026-03-15T10:00:00").atServerOffset()
        val MARCH_20: OffsetDateTime = LocalDateTime.parse("2026-03-20T10:00:00").atServerOffset()
    }
}

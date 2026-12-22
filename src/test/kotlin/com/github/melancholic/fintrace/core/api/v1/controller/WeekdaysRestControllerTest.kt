package com.github.melancholic.fintrace.core.api.v1.controller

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
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.*

/** `GET /statistics/weekdays` (3.16): the contract, the bounds and the refusals (§11.4). */
@Import(TestcontainersConfiguration::class)
@SpringBootTest
@AutoConfigureMockMvc
class WeekdaysRestControllerTest(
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
    private lateinit var wallet: UUID
    private lateinit var categoryId: UUID

    private val weekdaysPath get() = "/api/v1/workspaces/$workspaceId/statistics/weekdays"

    // Monday 2026-11-02 to Sunday 2026-11-29: four of every weekday
    private val november = "from=2026-11-02&to=2026-11-29"

    @BeforeEach
    fun clean() {
        TestWorkspaces.reset(jdbc)
        workspaceId = TestWorkspaces.create(workspaceDAO, usersDAO)
        wallet = TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "wallet", currency = "EUR")
        categoryId = TestWorkspaces.seedCategory(categoryDAO, workspaceId)
    }

    @Test
    fun `answers seven rows, Monday first, each weekday's average spending and its ratio to the daily mean`() {
        operation(wallet, "2026-11-02T09:00:00", "-40.0000")
        operation(wallet, "2026-11-03T09:00:00", "100.0000")

        mvc.perform(getInCallerZone("$weekdaysPath?$november").with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.from").value("2026-11-02"))
            .andExpect(jsonPath("$.to").value("2026-11-29"))
            .andExpect(jsonPath("$.weekdays.length()").value(7))
            .andExpect(jsonPath("$.weekdays[0].weekday").value("MONDAY"))
            .andExpect(jsonPath("$.weekdays[6].weekday").value("SUNDAY"))
            .andExpect(jsonPath("$.weekdays[0].days").value(4))
            .andExpect(jsonPath("$.weekdays[0].average.byCurrency[0].currency").value("EUR"))
            .andExpect(jsonPath("$.weekdays[0].average.byCurrency[0].total").value(10.0))
            .andExpect(jsonPath("$.weekdays[0].average.byCurrency[0].ratio").value(7.0))
            .andExpect(jsonPath("$.weekdays[0].average.converted.total").value(10.0))
            .andExpect(jsonPath("$.weekdays[0].average.converted.ratio").value(7.0))
            // Tuesday's income is not spending
            .andExpect(jsonPath("$.weekdays[1].average.byCurrency[0].total").value(0.0))
            .andExpect(jsonPath("$.perDay.byCurrency[0].currency").value("EUR"))
            .andExpect(jsonPath("$.perDay.byCurrency[0].total").value(1.4286))
            .andExpect(jsonPath("$.perDay.byCurrency[0].ratio").doesNotExist())
            .andExpect(jsonPath("$.perDay.converted.total").value(1.43))
            .andExpect(jsonPath("$.day").doesNotExist())
    }

    @Test
    fun `perDay divides by the period as asked, not by the year its query reads`() {
        // Wednesday 2026-11-04 to Friday 2026-11-13: ten days
        operation(wallet, "2026-10-26T09:00:00", "-1000.0000")
        operation(wallet, "2026-11-05T09:00:00", "-25.0000")

        mvc.perform(getInCallerZone("$weekdaysPath?from=2026-11-04&to=2026-11-13").with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.perDay.byCurrency[0].total").value(2.5))
            .andExpect(jsonPath("$.weekdays[3].average.byCurrency[0].ratio").value(5.0))
        // cashflow on the same bounds starts its year bucket on 1 January: 1025 over 317 days
        mvc.perform(
            getInCallerZone("/api/v1/workspaces/$workspaceId/statistics/cashflow?from=2026-11-04&to=2026-11-13&granularity=YEAR")
                .with(user(USER))
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.totals.perDay.expense.byCurrency[0].total").value(3.2334))
    }

    @Test
    fun `leaves transfers out`() {
        val savings = TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "savings", currency = "EUR")
        operation(wallet, "2026-11-02T09:00:00", "-40.0000")
        TestWorkspaces.seedTransferPair(
            operationDAO,
            workspaceId,
            wallet,
            savings,
            occurredAt = LocalDateTime.parse("2026-11-02T10:00:00").atServerOffset(),
        )

        mvc.perform(getInCallerZone("$weekdaysPath?$november").with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.weekdays[0].average.byCurrency[0].total").value(10.0))
    }

    @Test
    fun `with day, answers that day's spending against its weekday's average`() {
        operation(wallet, "2026-11-02T09:00:00", "-40.0000")

        mvc.perform(getInCallerZone("$weekdaysPath?$november&day=2026-11-02").with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.day.date").value("2026-11-02"))
            .andExpect(jsonPath("$.day.weekday").value("MONDAY"))
            .andExpect(jsonPath("$.day.expense.byCurrency[0].total").value(40.0))
            .andExpect(jsonPath("$.day.expense.byCurrency[0].ratio").value(4.0))
            .andExpect(jsonPath("$.day.expense.converted.ratio").value(4.0))
    }

    @Test
    fun `without from it starts at the first operation, not at an earlier anchor`() {
        anchor(wallet, "2021-01-01T09:00:00", "100.0000")
        operation(wallet, "2026-11-02T09:00:00", "-5.0000")

        mvc.perform(getInCallerZone("$weekdaysPath?to=2026-11-29").with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.from").value("2026-11-02"))
            .andExpect(jsonPath("$.weekdays[0].days").value(4))
    }

    @Test
    fun `a to after today counts only the days up to today`() {
        val today = LocalDate.now()
        operation(wallet, "${today.minusDays(6)}T00:00:00", "-7.0000")

        mvc.perform(getInCallerZone("$weekdaysPath?from=${today.minusDays(6)}&to=${today.plusDays(10)}").with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.to").value(today.toString()))
            .andExpect(jsonPath("$.perDay.byCurrency[0].total").value(1.0))
            .everyWeekdayHas(days = 1)
    }

    @Test
    fun `a period that has not started answers seven rows with no days, its bounds as asked`() {
        val from = LocalDate.now().plusDays(5)
        val to = LocalDate.now().plusDays(20)

        mvc.perform(getInCallerZone("$weekdaysPath?from=$from&to=$to").with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.from").value(from.toString()))
            .andExpect(jsonPath("$.to").value(to.toString()))
            .andExpect(jsonPath("$.weekdays.length()").value(7))
            .andExpect(jsonPath("$.perDay.byCurrency.length()").value(0))
            .everyWeekdayHas(days = 0)
    }

    @Test
    fun `a workspace with no operation answers today alone`() {
        val today = LocalDate.now()

        mvc.perform(getInCallerZone(weekdaysPath).with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.from").value(today.toString()))
            .andExpect(jsonPath("$.to").value(today.toString()))
            .andExpect(jsonPath("$.weekdays.length()").value(7))
            .andExpect(jsonPath("$.weekdays[${today.dayOfWeek.value - 1}].days").value(1))
    }

    @Test
    fun `filters by accountIds`() {
        val savings = TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "savings", currency = "GBP")
        operation(wallet, "2026-11-02T09:00:00", "-40.0000")
        operation(savings, "2026-11-02T09:00:00", "-8.0000")

        mvc.perform(getInCallerZone("$weekdaysPath?$november&accountIds=$savings").with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.weekdays[0].average.byCurrency.length()").value(1))
            .andExpect(jsonPath("$.weekdays[0].average.byCurrency[0].currency").value("GBP"))
            .andExpect(jsonPath("$.weekdays[0].average.byCurrency[0].total").value(2.0))
    }

    @Test
    fun `refuses from after to`() {
        mvc.perform(getInCallerZone("$weekdaysPath?from=2026-03-01&to=2026-01-01").with(user(USER)))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("from"))
    }

    @Test
    fun `refuses a day outside the period`() {
        mvc.perform(getInCallerZone("$weekdaysPath?$november&day=2026-12-01").with(user(USER)))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("day"))
    }

    @Test
    fun `refuses a day after today`() {
        val today = LocalDate.now()

        mvc.perform(getInCallerZone("$weekdaysPath?from=${today.minusDays(6)}&day=${today.plusDays(1)}").with(user(USER)))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("day"))
        mvc.perform(
            getInCallerZone("$weekdaysPath?from=${today.plusDays(5)}&to=${today.plusDays(20)}&day=${today.plusDays(6)}")
                .with(user(USER))
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("day"))
    }

    @Test
    fun `targetCurrency=usd is 400 naming targetCurrency`() {
        mvc.perform(getInCallerZone("$weekdaysPath?targetCurrency=usd").with(user(USER)))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("targetCurrency"))
    }

    @Test
    fun `refuses an account that is not this workspace's`() {
        mvc.perform(getInCallerZone("$weekdaysPath?$november&accountIds=${UUID.randomUUID()}").with(user(USER)))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("accountIds"))
    }

    @Test
    fun `answers not found for a workspace the caller cannot reach`() {
        mvc.perform(getInCallerZone("/api/v1/workspaces/${UUID.randomUUID()}/statistics/weekdays").with(user(USER)))
            .andExpect(status().isNotFound)
    }

    @Test
    fun `rejects an unauthenticated read`() {
        mvc.perform(getInCallerZone(weekdaysPath)).andExpect(status().isUnauthorized)
    }

    private fun ResultActions.everyWeekdayHas(days: Int): ResultActions =
        (0..6).fold(this) { actions, i -> actions.andExpect(jsonPath("$.weekdays[$i].days").value(days)) }

    private fun operation(
        account: UUID,
        occurredAt: String,
        amount: String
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
            occurredAt = LocalDateTime.parse(occurredAt).atServerOffset(),
            recordedAt = LocalDateTime.parse(occurredAt).toInstant(ZoneOffset.UTC),
        )
    )

    private fun anchor(
        account: UUID,
        occurredAt: String,
        value: String
    ) = anchorDAO.create(
        BalanceAnchorProjection(
            id = UUID.randomUUID(),
            workspaceId = workspaceId,
            accountId = account,
            value = BigDecimal(value),
            occurredAt = LocalDateTime.parse(occurredAt).atServerOffset(),
            externalRef = null,
            recordedAt = LocalDateTime.parse(occurredAt).toInstant(ZoneOffset.UTC),
        )
    )

    private companion object {
        val USER = TestWorkspaces.TEST_SUBJECT
    }
}

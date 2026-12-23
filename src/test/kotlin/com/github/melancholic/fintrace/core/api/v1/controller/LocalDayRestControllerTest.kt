package com.github.melancholic.fintrace.core.api.v1.controller

import com.github.melancholic.fintrace.core.TestWorkspaces
import com.github.melancholic.fintrace.core.TestcontainersConfiguration
import com.github.melancholic.fintrace.core.dao.UsersDAO
import com.github.melancholic.fintrace.core.dao.WorkspaceDAO
import com.github.melancholic.fintrace.core.dao.projection.AccountProjectionDAO
import com.github.melancholic.fintrace.core.dao.projection.CategoryProjectionDAO
import com.github.melancholic.fintrace.core.dao.projection.OperationProjectionDAO
import com.github.melancholic.fintrace.core.domain.entity.OperationKind
import com.github.melancholic.fintrace.core.domain.projection.OperationProjection
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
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
import java.time.OffsetDateTime
import java.util.*

/** Both expenses fall on Sunday the 15th in every report, whichever zone the caller is in. */
@Import(TestcontainersConfiguration::class)
@SpringBootTest
@AutoConfigureMockMvc
class LocalDayRestControllerTest(
    @Autowired private val mvc: MockMvc,
    @Autowired private val jdbc: JdbcClient,
    @Autowired private val workspaceDAO: WorkspaceDAO,
    @Autowired private val usersDAO: UsersDAO,
    @Autowired private val accountDAO: AccountProjectionDAO,
    @Autowired private val categoryDAO: CategoryProjectionDAO,
    @Autowired private val operationDAO: OperationProjectionDAO,
) {

    private lateinit var workspaceId: UUID
    private lateinit var wallet: UUID
    private lateinit var categoryId: UUID

    private val statisticsPath get() = "/api/v1/workspaces/$workspaceId/statistics"

    @BeforeEach
    fun seed() {
        TestWorkspaces.reset(jdbc)
        workspaceId = TestWorkspaces.create(workspaceDAO, usersDAO)
        wallet = TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "wallet", currency = "EUR")
        categoryId = TestWorkspaces.seedCategory(categoryDAO, workspaceId)

        expense("2026-03-15T23:59:59+02:00", "-10.0000")
        expense("2026-03-15T01:00:00+09:00", "-20.0000")
    }

    @ParameterizedTest
    @ValueSource(strings = [TOKYO, NEW_YORK])
    fun `cashflow books both on the 15th`(zone: String) {
        mvc.perform(get("$statisticsPath/cashflow?granularity=DAY&from=2026-03-14&to=2026-03-15&timeZone=$zone").with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.buckets[1].start").value("2026-03-15"))
            .andExpect(jsonPath("$.buckets[1].expense.byCurrency[0].total").value(30.0))
            .andExpect(jsonPath("$.buckets[0].expense.byCurrency[0].total").value(0.0))
    }

    @ParameterizedTest
    @ValueSource(strings = [TOKYO, NEW_YORK])
    fun `category totals for the 15th hold both`(zone: String) {
        mvc.perform(get("$statisticsPath/categories/totals?kind=EXPENSE&from=2026-03-15&to=2026-03-15&timeZone=$zone").with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.rows[?(@.categoryId == '$categoryId')].total.byCurrency[0].total").value(30.0))
    }

    @ParameterizedTest
    @ValueSource(strings = [TOKYO, NEW_YORK])
    fun `the heatmap puts both on Sunday`(zone: String) {
        mvc.perform(get("$statisticsPath/weekdays?from=2026-03-15&to=2026-03-15&timeZone=$zone").with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.weekdays[6].weekday").value("SUNDAY"))
            .andExpect(jsonPath("$.weekdays[6].average.byCurrency[0].total").value(30.0))
    }

    @ParameterizedTest
    @ValueSource(strings = [TOKYO, NEW_YORK])
    fun `the balance series changes on the 15th`(zone: String) {
        mvc.perform(get("$statisticsPath/balances/series?granularity=DAY&from=2026-03-14&to=2026-03-15&timeZone=$zone").with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.buckets[0].balance.byCurrency[0].total").value(0.0))
            .andExpect(jsonPath("$.buckets[1].balance.byCurrency[0].total").value(-30.0))
    }

    private fun expense(occurredAt: String, amount: String) = operationDAO.create(
        OperationProjection(
            id = UUID.randomUUID(),
            workspaceId = workspaceId,
            amount = BigDecimal(amount),
            kind = OperationKind.EXPENSE,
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

    private companion object {
        val USER = TestWorkspaces.TEST_SUBJECT
        const val TOKYO = "Asia/Tokyo"
        const val NEW_YORK = "America/New_York"
    }
}

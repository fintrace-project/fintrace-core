package com.github.melancholic.fintrace.core.api.v1.controller

import com.github.melancholic.fintrace.core.TestWorkspaces
import com.github.melancholic.fintrace.core.TestcontainersConfiguration
import com.github.melancholic.fintrace.core.atServerOffset
import com.github.melancholic.fintrace.core.dao.UsersDAO
import com.github.melancholic.fintrace.core.dao.WorkspaceDAO
import com.github.melancholic.fintrace.core.dao.projection.AccountProjectionDAO
import com.github.melancholic.fintrace.core.dao.projection.BalanceAnchorProjectionDAO
import com.github.melancholic.fintrace.core.domain.projection.BalanceAnchorProjection
import com.github.melancholic.fintrace.core.getInCallerZone
import com.github.melancholic.fintrace.core.util.TimestampProvider
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.*

/** A date after today converts at today's rate: none is published later, and the USD one is 9 days old (D5). */
@Import(TestcontainersConfiguration::class, FutureDateConversionRestControllerTest.FixedClock::class)
@SpringBootTest
@AutoConfigureMockMvc
class FutureDateConversionRestControllerTest(
    @Autowired private val mvc: MockMvc,
    @Autowired private val jdbc: JdbcClient,
    @Autowired private val workspaceDAO: WorkspaceDAO,
    @Autowired private val usersDAO: UsersDAO,
    @Autowired private val accountDAO: AccountProjectionDAO,
    @Autowired private val anchorDAO: BalanceAnchorProjectionDAO,
) {

    @TestConfiguration
    class FixedClock {
        @Bean
        @Primary
        fun fixedTimestampProvider() = object : TimestampProvider {
            override fun now(): Instant = TODAY.atTime(12, 0).toInstant(ZoneOffset.UTC)
            override fun today(zone: ZoneId): LocalDate = TODAY
        }
    }

    private lateinit var workspaceId: UUID

    private val statistics get() = "/api/v1/workspaces/$workspaceId/statistics"

    @BeforeEach
    fun clean() {
        TestWorkspaces.reset(jdbc)
        workspaceId = TestWorkspaces.create(workspaceDAO, usersDAO)
        val dollars = TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "dollars", currency = "USD")
        anchorDAO.create(
            BalanceAnchorProjection(
                id = UUID.randomUUID(),
                workspaceId = workspaceId,
                accountId = dollars,
                value = BigDecimal("110.0000"),
                occurredAt = LocalDateTime.parse("2026-03-28T10:00:00").atServerOffset(),
                externalRef = null,
                recordedAt = Instant.parse("2026-03-28T10:00:00Z"),
            )
        )
    }

    @Test
    fun `a series bucket ending after today converts at today's rate`() {
        mvc.perform(getInCallerZone("$statistics/balances/series?granularity=MONTH&from=2026-04-01&to=2026-04-30").with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.buckets[0].balance.converted.total").value(100.00))
    }

    @Test
    fun `balances as of a date after today convert at today's rate`() {
        mvc.perform(getInCallerZone("$statistics/balances/currencies?asOf=2026-04-30").with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.totals.converted.total").value(100.00))
    }

    private companion object {
        val USER = TestWorkspaces.TEST_SUBJECT
        val TODAY: LocalDate = LocalDate.of(2026, 4, 5)
    }
}

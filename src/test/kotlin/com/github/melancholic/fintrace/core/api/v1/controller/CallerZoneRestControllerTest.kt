package com.github.melancholic.fintrace.core.api.v1.controller

import com.github.melancholic.fintrace.core.TestWorkspaces
import com.github.melancholic.fintrace.core.TestcontainersConfiguration
import com.github.melancholic.fintrace.core.dao.UsersDAO
import com.github.melancholic.fintrace.core.service.WorkspaceService
import com.github.melancholic.fintrace.core.util.TimestampProvider
import com.jayway.jsonpath.JsonPath
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.RequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.*

/** "Today" and "now" are the caller's: at 21:30 UTC it is already the 16th in Tokyo and still the 15th in New York. */
@Import(TestcontainersConfiguration::class, CallerZoneRestControllerTest.FixedClock::class)
@SpringBootTest
@AutoConfigureMockMvc
class CallerZoneRestControllerTest(
    @Autowired private val mvc: MockMvc,
    @Autowired private val jdbc: JdbcClient,
    @Autowired private val workspaceService: WorkspaceService,
    @Autowired private val usersDAO: UsersDAO,
    @Autowired private val transactions: TransactionTemplate,
) {

    @TestConfiguration
    class FixedClock {
        @Bean
        @Primary
        fun fixedTimestampProvider() = object : TimestampProvider {
            override fun now(): Instant = NOW
            override fun today(zone: ZoneId): LocalDate = LocalDate.ofInstant(NOW, zone)
        }
    }

    private lateinit var workspaceId: UUID

    private val workspacePath get() = "/api/v1/workspaces/$workspaceId"

    @BeforeEach
    fun seed() {
        TestWorkspaces.reset(jdbc)
        workspaceId = TestWorkspaces.createWithCategories(transactions, workspaceService, usersDAO)
    }

    @Test
    fun `a statistics call without a zone is refused`() {
        mvc.perform(get("$workspacePath/statistics/balances/accounts").with(user(USER)))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"))
    }

    @Test
    fun `a statistics call with an unknown zone is refused`() {
        mvc.perform(get("$workspacePath/statistics/balances/accounts?timeZone=Mars/Olympus").with(user(USER)))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"))
    }

    @Test
    fun `balances default to the caller's today`() {
        mvc.perform(get("$workspacePath/statistics/balances/accounts?timeZone=$TOKYO").with(user(USER)))
            .andExpect(jsonPath("$.asOf").value("2026-12-16"))
        mvc.perform(get("$workspacePath/statistics/balances/accounts?timeZone=$NEW_YORK").with(user(USER)))
            .andExpect(jsonPath("$.asOf").value("2026-12-15"))
    }

    @Test
    fun `a period's end defaults to the caller's today`() {
        val cashflow = "$workspacePath/statistics/cashflow?granularity=DAY&from=2026-12-15"

        mvc.perform(get("$cashflow&timeZone=$TOKYO").with(user(USER)))
            .andExpect(jsonPath("$.to").value("2026-12-16"))
        mvc.perform(get("$cashflow&timeZone=$NEW_YORK").with(user(USER)))
            .andExpect(jsonPath("$.to").value("2026-12-15"))
    }

    @Test
    fun `a weekday's day is after today only in the caller's zone`() {
        val weekdays = "$workspacePath/statistics/weekdays?from=2026-12-01&day=2026-12-16"

        mvc.perform(get("$weekdays&timeZone=$TOKYO").with(user(USER)))
            .andExpect(status().isOk)
        mvc.perform(get("$weekdays&timeZone=$NEW_YORK").with(user(USER)))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("day"))
    }

    @Test
    fun `an anchor recorded now is dated at the caller's offset`() {
        val accountId = createAccount("""{"name":"wallet","currency":"EUR"}""")

        mvc.perform(
            post("$workspacePath/accounts/$accountId/balance-anchors?timeZone=$TOKYO").with(user(USER)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("""{"value":"100.0000"}""")
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.occurredAt").value("2026-12-16T06:30:00+09:00"))
    }

    @Test
    fun `an anchor with neither a time nor a zone is refused`() {
        val accountId = createAccount("""{"name":"wallet","currency":"EUR"}""")

        mvc.perform(posting("accounts/$accountId/balance-anchors", """{"value":"100.0000"}"""))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("timeZone"))
    }

    @Test
    fun `an anchor keeps the time and the offset it was sent with, zone or no zone`() {
        val accountId = createAccount("""{"name":"wallet","currency":"EUR"}""")
        val path = "accounts/$accountId/balance-anchors"

        mvc.perform(posting(path, """{"value":"100.0000","occurredAt":"2026-12-15T10:00:00+01:00"}"""))
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.occurredAt").value("2026-12-15T10:00:00+01:00"))
        mvc.perform(posting("$path?timeZone=$TOKYO", """{"value":"90.0000","occurredAt":"2026-12-15T11:00:00+01:00"}"""))
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.occurredAt").value("2026-12-15T11:00:00+01:00"))
    }

    @Test
    fun `an anchor sent with a future time is refused`() {
        val accountId = createAccount("""{"name":"wallet","currency":"EUR"}""")

        mvc.perform(
            posting("accounts/$accountId/balance-anchors", """{"value":"100.0000","occurredAt":"2026-12-15T21:30:01Z"}""")
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("occurredAt"))
    }

    @Test
    fun `an anchor sent with a time before the newest one is refused`() {
        val accountId = createAccount(DATED_ACCOUNT)

        mvc.perform(
            posting("accounts/$accountId/balance-anchors", """{"value":"90.0000","occurredAt":"2026-12-15T09:59:59+01:00"}""")
        )
            .andExpect(status().isConflict)
            .andExpect(jsonPath("$.code").value("ANCHOR_ORDER"))
    }

    @Test
    fun `an expense made after a balance still counts when the balance arrives later`() {
        val accountId = createAccount("""{"name":"wallet","currency":"EUR"}""")
        mvc.perform(
            posting(
                "operations",
                """{"kind":"EXPENSE","amount":30,"accountId":"$accountId","occurredAt":"2026-12-15T11:00:00+01:00"}"""
            )
        ).andExpect(status().isCreated)

        mvc.perform(
            posting("accounts/$accountId/balance-anchors", """{"value":"100.0000","occurredAt":"2026-12-15T10:00:00+01:00"}""")
        ).andExpect(status().isCreated)

        mvc.perform(get("$workspacePath/statistics/balances/accounts?timeZone=$TOKYO").with(user(USER)))
            .andExpect(jsonPath("$.balances[0].balance").value(70.0))
    }

    @Test
    fun `a dated anchor sent again answers ID_TAKEN though a newer one was recorded since`() {
        val accountId = createAccount("""{"name":"wallet","currency":"EUR"}""")
        val path = "accounts/$accountId/balance-anchors"
        val first = """{"id":"$ANCHOR","value":"100.0000","occurredAt":"2026-12-15T10:00:00+01:00"}"""
        mvc.perform(posting(path, first)).andExpect(status().isCreated)
        mvc.perform(posting(path, """{"value":"90.0000","occurredAt":"2026-12-15T11:00:00+01:00"}"""))
            .andExpect(status().isCreated)

        mvc.perform(posting(path, first))
            .andExpect(status().isConflict)
            .andExpect(jsonPath("$.code").value("ID_TAKEN"))
    }

    @Test
    fun `an account's initial balance is dated now at the caller's offset`() {
        val accountId = createAccount("""{"name":"wallet","currency":"EUR","initialBalance":"100.0000"}""")

        mvc.perform(get("$workspacePath/accounts/$accountId/balance-anchors").with(user(USER)))
            .andExpect(jsonPath("$.items[0].occurredAt").value("2026-12-16T06:30:00+09:00"))
    }

    @Test
    fun `an initial balance keeps the time and the offset it was sent with, zone or no zone`() {
        listOf("accounts", "accounts?timeZone=$TOKYO").forEach { path ->
            val accountId = idOf(posting(path, DATED_ACCOUNT))

            mvc.perform(get("$workspacePath/accounts/$accountId/balance-anchors").with(user(USER)))
                .andExpect(jsonPath("$.items[0].occurredAt").value("2026-12-15T10:00:00+01:00"))
        }
    }

    @Test
    fun `an initial balance with neither a time nor a zone is refused`() {
        mvc.perform(posting("accounts", """{"name":"wallet","currency":"EUR","initialBalance":"100.0000"}"""))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("timeZone"))
    }

    @Test
    fun `an account without an initial balance needs no zone`() {
        val accountId = idOf(posting("accounts", """{"name":"wallet","currency":"EUR"}"""))

        mvc.perform(get("$workspacePath/accounts/$accountId/balance-anchors").with(user(USER)))
            .andExpect(jsonPath("$.items.length()").value(0))
    }

    @Test
    fun `the time of an initial balance that was not sent is refused`() {
        mvc.perform(posting("accounts", """{"name":"wallet","currency":"EUR","initialBalanceAt":"2026-12-15T10:00:00+01:00"}"""))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("initialBalance"))
    }

    @Test
    fun `an initial balance sent with a future time is refused`() {
        mvc.perform(
            posting(
                "accounts",
                """{"name":"wallet","currency":"EUR","initialBalance":"100.0000","initialBalanceAt":"2026-12-15T21:30:01Z"}"""
            )
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("initialBalanceAt"))
    }

    @Test
    fun `an imported anchor ahead of the server's wall clock is accepted while its instant is past`() {
        // 00:30 on the 16th in Tokyo is 15:30 UTC on the 15th, six hours before the clock
        mvc.perform(importing(anchorAt("2026-12-16T00:30:00+09:00")))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.status").value("SUCCEEDED"))
    }

    @Test
    fun `an imported anchor after the clock's instant is refused`() {
        mvc.perform(importing(anchorAt("2026-12-15T22:30:00Z")))
            .andExpect(status().isUnprocessableContent)
    }

    @Test
    fun `an imported initial balance without its time is refused`() {
        mvc.perform(
            importing(
                """
                {"accounts":[{"id":"$ACCOUNT","externalRef":null,"name":"wallet","currency":"EUR","icon":null,
                  "initialBalance":"100.0000","initialBalanceAt":null}]}
                """
            )
        )
            .andExpect(status().isUnprocessableContent)
            .andExpect(jsonPath("$.problems[0].aggregateType").value("ACCOUNT"))
    }

    private fun createAccount(body: String): String = idOf(posting("accounts?timeZone=$TOKYO", body))

    private fun idOf(create: RequestBuilder): String =
        JsonPath.read(mvc.perform(create).andExpect(status().isCreated).andReturn().response.contentAsString, "$.id")

    private fun posting(path: String, body: String) = post("$workspacePath/$path").with(user(USER)).with(csrf())
        .contentType(MediaType.APPLICATION_JSON).content(body)

    private fun importing(payload: String) = post("$workspacePath/import").with(user(USER)).with(csrf())
        .contentType(MediaType.APPLICATION_JSON)
        .content("""{"importerName":"mok","importerVersion":"1.2.3","payload":$payload}""")

    private fun anchorAt(occurredAt: String) = """
        {"accounts":[{"id":"$ACCOUNT","externalRef":null,"name":"wallet","currency":"EUR","icon":null,
          "initialBalance":null,"initialBalanceAt":null}],
         "balanceAnchors":[{"id":"$ANCHOR","externalRef":null,"accountId":"$ACCOUNT",
          "occurredAt":"$occurredAt","value":"100.0000"}]}
        """

    private companion object {
        val USER = TestWorkspaces.TEST_SUBJECT
        val NOW: Instant = Instant.parse("2026-12-15T21:30:00Z")
        const val TOKYO = "Asia/Tokyo"
        const val NEW_YORK = "America/New_York"
        const val DATED_ACCOUNT =
            """{"name":"wallet","currency":"EUR","initialBalance":"100.0000","initialBalanceAt":"2026-12-15T10:00:00+01:00"}"""
        const val ACCOUNT = "01930000-0000-7000-8000-00000000cca1"
        const val ANCHOR = "01930000-0000-7000-8000-0000000000b1"
    }
}

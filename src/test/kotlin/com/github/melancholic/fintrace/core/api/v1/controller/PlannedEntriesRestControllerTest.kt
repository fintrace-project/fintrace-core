package com.github.melancholic.fintrace.core.api.v1.controller

import com.github.melancholic.fintrace.core.TestWorkspaces
import com.github.melancholic.fintrace.core.TestcontainersConfiguration
import com.github.melancholic.fintrace.core.dao.UsersDAO
import com.github.melancholic.fintrace.core.service.WorkspaceService
import com.github.melancholic.fintrace.core.util.TimestampProvider
import com.jayway.jsonpath.JsonPath
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.transaction.support.TransactionTemplate
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.assertEquals

/** An entry dated after the caller's today is planned: accepted, and counted once its day comes (§4.5.1). */
@Import(TestcontainersConfiguration::class, PlannedEntriesRestControllerTest.MovableClock::class)
@SpringBootTest
@AutoConfigureMockMvc
class PlannedEntriesRestControllerTest(
    @Autowired private val mvc: MockMvc,
    @Autowired private val jdbc: JdbcClient,
    @Autowired private val clock: SettableClock,
    @Autowired private val workspaceService: WorkspaceService,
    @Autowired private val usersDAO: UsersDAO,
    @Autowired private val transactions: TransactionTemplate,
) {

    class SettableClock : TimestampProvider {
        @Volatile
        var now: Instant = NOON

        override fun now(): Instant = now
        override fun today(zone: ZoneId): LocalDate = LocalDate.ofInstant(now, zone)
    }

    @TestConfiguration
    class MovableClock {
        @Bean
        @Primary
        fun settableClock() = SettableClock()
    }

    private lateinit var workspacePath: String
    private lateinit var wallet: String
    private lateinit var savings: String

    @BeforeEach
    fun seed() {
        clock.now = NOON
        TestWorkspaces.reset(jdbc)
        workspacePath = newWorkspace()
        wallet = createAccount("wallet")
        savings = createAccount("savings")
        spend("100", "2026-12-10T10:00:00Z")
    }

    @Test
    fun `an operation later today counts today`() {
        spend("20", "2026-12-25T23:59:59Z")

        assertSpent("120")
    }

    @Test
    fun `an operation dated tomorrow counts nowhere until its day comes`() {
        spend("20", "2026-12-26T00:00:00Z")
        val events = eventCount()

        assertSpent("100")

        clock.now = Instant.parse("2026-12-26T00:00:01Z")

        assertSpent("120")
        assertEquals(events, eventCount(), "no write turns a planned entry into an ordinary one")
    }

    @Test
    fun `a balance asked for at a future day includes what is planned up to it`() {
        spend("20", "2026-12-28T10:00:00Z")
        spend("7", "2026-12-30T10:00:00Z")

        assertMoney("-100", balanceOf(wallet))
        assertMoney("-120", balanceOf(wallet, asOf = "2026-12-28"))
    }

    @Test
    fun `a planned transfer moves both accounts on its day`() {
        write(
            post("$workspacePath/transfers"),
            """{"occurredAt":"2026-12-26T09:00:00Z","source":{"accountId":"$wallet","amount":30},
                "target":{"accountId":"$savings","amount":30}}""",
        )

        assertMoney("-100", balanceOf(wallet))
        assertMoney("0", balanceOf(savings))

        clock.now = Instant.parse("2026-12-26T00:00:01Z")

        assertMoney("-130", balanceOf(wallet))
        assertMoney("30", balanceOf(savings))
    }

    @Test
    fun `a planned operation moved into the past counts at once`() {
        val id = spend("20", "2026-12-28T10:00:00Z")
        val others = JsonPath.read<String>(read("$workspacePath/operations/$id"), "$.categoryId")

        write(
            put("$workspacePath/operations/$id"),
            """{"kind":"EXPENSE","amount":20,"accountId":"$wallet","categoryId":"$others","occurredAt":"2026-12-24T10:00:00Z"}""",
        )

        assertSpent("120")
    }

    @Test
    fun `one entry is planned for a caller whose day it has not reached`() {
        clock.now = Instant.parse("2026-12-25T21:00:00Z")
        spend("20", "2026-12-26T07:00:00+09:00")

        assertMoney("120", cashflowSpent("Asia/Tokyo"))
        assertMoney("100", cashflowSpent("America/New_York"))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "cashflow?granularity=DAY",
            "balances/series?granularity=DAY",
            "categories/totals?kind=EXPENSE",
            "categories/top?kind=EXPENSE&limit=5",
        ]
    )
    fun `a period wholly after today is answered, not refused`(report: String) {
        spend("20", "2026-12-28T10:00:00Z")

        val answer = read("$workspacePath/statistics/$report&from=2026-12-27&to=2026-12-31&timeZone=UTC")

        val spent: List<Any> = JsonPath.read(answer, "$..expense.byCurrency[?(@.total != 0)]")
        val categories: List<Any> = JsonPath.read(answer, "$..selfTotal.byCurrency[*]")
        assertEquals(emptyList(), spent + categories)
        assertEquals("2026-12-31", JsonPath.read(answer, "$.to"))
    }

    @Test
    fun `a balance series wholly after today stays at today's balance`() {
        spend("20", "2026-12-28T10:00:00Z")

        val series = read("$workspacePath/statistics/balances/series?granularity=DAY&from=2026-12-29&to=2026-12-31&timeZone=UTC")

        // The opening stops at today as well, or the planned entry would show as a change
        JsonPath.read<List<Any>>(series, "$..balance.byCurrency[0].total").forEach { assertMoney("-100", it) }
        assertMoney("0", JsonPath.read(series, "$.totals.byCurrency[0].change"))
        assertMoney("-100", JsonPath.read(series, "$.opening.byCurrency[0].total"))
    }

    @Test
    fun `import accepts a planned operation`() {
        workspacePath = newWorkspace()

        write(
            post("$workspacePath/import"),
            """{"importerName":"mok","importerVersion":"1.2.3","payload":{
                "accounts":[{"id":"$IMPORTED_ACCOUNT","name":"imported","currency":"EUR"}],
                "operations":[{"id":"$IMPORTED_OPERATION","occurredAt":"2026-12-26T10:00:00Z","amount":5,
                  "kind":"INCOME","accountId":"$IMPORTED_ACCOUNT"}]}}""",
        )

        assertMoney("0", balanceOf(IMPORTED_ACCOUNT))
        assertMoney("5", balanceOf(IMPORTED_ACCOUNT, asOf = "2026-12-26"))
    }

    // In every report, over a December that ends after today
    private fun assertSpent(expected: String) {
        val december = "from=2026-12-01&to=2026-12-31&timeZone=UTC"
        val statistics = "$workspacePath/statistics"

        assertMoney("-$expected", balanceOf(wallet))
        assertMoney(expected, cashflowSpent("UTC"))
        assertMoney(
            expected,
            JsonPath.read<List<Any>>(
                read("$statistics/categories/totals?kind=EXPENSE&$december"),
                "$.rows[*].selfTotal.byCurrency[*].total",
            ).single(),
        )
        assertMoney(
            expected,
            JsonPath.read(read("$statistics/categories/top?kind=EXPENSE&limit=5&$december"), "$.total.byCurrency[0].total"),
        )
        assertMoney(
            "-$expected",
            JsonPath.read(
                read("$statistics/balances/series?granularity=MONTH&$december"),
                "$.buckets[0].balance.byCurrency[0].total",
            ),
        )
    }

    private fun cashflowSpent(zone: String): Any = JsonPath.read(
        read("$workspacePath/statistics/cashflow?granularity=MONTH&from=2026-12-01&to=2026-12-31&timeZone=$zone"),
        "$.totals.expense.byCurrency[0].total",
    )

    private fun balanceOf(accountId: String, asOf: String? = null): Any = JsonPath.read<List<Any>>(
        read("$workspacePath/statistics/balances/accounts?timeZone=UTC" + asOf?.let { "&asOf=$it" }.orEmpty()),
        "$.balances[?(@.accountId == '$accountId')].balance",
    ).single()

    private fun assertMoney(expected: String, actual: Any) =
        assertEquals(0, BigDecimal(expected).compareTo(BigDecimal(actual.toString())), "expected $expected, was $actual")

    private fun newWorkspace() = "/api/v1/workspaces/" + TestWorkspaces.createWithCategories(transactions, workspaceService, usersDAO)

    private fun createAccount(name: String): String =
        JsonPath.read(write(post("$workspacePath/accounts?timeZone=UTC"), """{"name":"$name","currency":"EUR"}"""), "$.id")

    private fun spend(amount: String, occurredAt: String): String = JsonPath.read(
        write(
            post("$workspacePath/operations"),
            """{"kind":"EXPENSE","amount":$amount,"accountId":"$wallet","occurredAt":"$occurredAt"}""",
        ),
        "$.id",
    )

    private fun eventCount() = jdbc.sql("SELECT count(*) FROM t_events").query(Int::class.java).single()

    private fun read(url: String): String = mvc.perform(get(url).with(user(USER)))
        .andExpect(status().isOk).andReturn().response.contentAsString

    private fun write(request: MockHttpServletRequestBuilder, body: String): String =
        mvc.perform(request.with(user(USER)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().is2xxSuccessful).andReturn().response.contentAsString

    private companion object {
        val USER = TestWorkspaces.TEST_SUBJECT
        val NOON: Instant = Instant.parse("2026-12-25T12:00:00Z")
        const val IMPORTED_ACCOUNT = "01930000-0000-7000-8000-00000000cca1"
        const val IMPORTED_OPERATION = "01930000-0000-7000-8000-0000000000c1"
    }
}

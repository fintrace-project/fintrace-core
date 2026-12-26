package com.github.melancholic.fintrace.core.api.v1.controller

import com.github.melancholic.fintrace.core.CALLER_ZONE
import com.github.melancholic.fintrace.core.TestWorkspaces
import com.github.melancholic.fintrace.core.TestcontainersConfiguration
import com.github.melancholic.fintrace.core.dao.UsersDAO
import com.github.melancholic.fintrace.core.dao.WorkspaceDAO
import com.github.melancholic.fintrace.core.dao.projection.AccountProjectionDAO
import com.github.melancholic.fintrace.core.util.UUIDv7Generator
import com.github.melancholic.fintrace.core.validation.NameExamples
import org.hamcrest.Matchers.nullValue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.net.URI
import java.util.*
import kotlin.test.assertEquals

/**
 * The HTTP contract for `/api/v1/workspaces/{workspaceId}/accounts`, through the real filter
 * chain against a real Postgres.
 */
@Import(TestcontainersConfiguration::class)
@SpringBootTest
@AutoConfigureMockMvc
class AccountsRestControllerTest(
    @Autowired private val mvc: MockMvc,
    @Autowired private val jdbc: JdbcClient,
    @Autowired private val workspaceDAO: WorkspaceDAO,
    @Autowired private val usersDAO: UsersDAO,
    @Autowired private val accountDAO: AccountProjectionDAO,
) {

    private lateinit var workspaceId: UUID
    private val accountsPath get() = "/api/v1/workspaces/$workspaceId/accounts"

    @BeforeEach
    fun clean() {
        TestWorkspaces.reset(jdbc)
        workspaceId = TestWorkspaces.create(workspaceDAO, usersDAO)
    }

    @Test
    fun `creates an account and returns its state`() {
        // The response carries what the client could not know: the id, the server's recordedAt,
        // and the archived flag it never sent.
        mvc.perform(createRequest(body(name = "cash-eur", currency = "EUR", icon = "icon.finance.wallet")))
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.id").exists())
            .andExpect(jsonPath("$.name").value("cash-eur"))
            .andExpect(jsonPath("$.currency").value("EUR"))
            .andExpect(jsonPath("$.icon").value("icon.finance.wallet"))
            .andExpect(jsonPath("$.archived").value(false))
            .andExpect(jsonPath("$.recordedAt").exists())
    }

    @Test
    fun `keeps the caller's id and answers a repeat with ID_TAKEN`() {
        val id = UUIDv7Generator().nextUUID()
        mvc.perform(createRequest(body(name = "wallet", id = id)))
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.id").value(id.toString()))

        mvc.perform(createRequest(body(name = "other", id = id)))
            .andExpect(status().isConflict)
            .andExpect(jsonPath("$.code").value("ID_TAKEN"))

        assertEquals(1, count())
    }

    @Test
    fun `points the Location header at the created account`() {
        val response = mvc.perform(createRequest()).andExpect(status().isCreated).andReturn().response
        val location = URI.create(response.getHeader("Location")!!).path

        assertEquals("$accountsPath/${idOf(response.contentAsString)}", location)

        mvc.perform(get(location).with(user(USER))).andExpect(status().isOk)
    }

    @Test
    fun `returns the account with the fields the mapper exposes`() {
        val id = createdId(name = "cash-eur", currency = "EUR", icon = "icon.finance.wallet")

        mvc.perform(get("$accountsPath/$id").with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.id").value(id.toString()))
            .andExpect(jsonPath("$.name").value("cash-eur"))
            .andExpect(jsonPath("$.currency").value("EUR"))
            .andExpect(jsonPath("$.icon").value("icon.finance.wallet"))
            .andExpect(jsonPath("$.archived").value(false))
            .andExpect(jsonPath("$.recordedAt").exists())
    }

    @Test
    fun `lists every account in one answer, with no page`() {
        createdId(name = "first")
        createdId(name = "second")

        mvc.perform(get(accountsPath).with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.items.length()").value(2))
            .andExpect(jsonPath("$.page").doesNotExist())
    }

    @Test
    fun `hides archived accounts from the listing by default`() {
        val kept = createdId(name = "kept")
        val archived = createdId(name = "gone")
        mvc.perform(delete("$accountsPath/$archived").with(user(USER)).with(csrf()))

        // §4.8: an archived account is not offered for selection, but is still reachable.
        mvc.perform(get(accountsPath).with(user(USER)))
            .andExpect(jsonPath("$.items.length()").value(1))
            .andExpect(jsonPath("$.items[0].id").value(kept.toString()))

        mvc.perform(get("$accountsPath?includeArchived=true").with(user(USER)))
            .andExpect(jsonPath("$.items.length()").value(2))
    }

    @Test
    fun `renames an account`() {
        val id = createdId(name = "before")

        mvc.perform(
            put("$accountsPath/$id").with(user(USER)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"name":"after","icon":"icon.finance.savings"}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.name").value("after"))
            .andExpect(jsonPath("$.icon").value("icon.finance.savings"))

        mvc.perform(get("$accountsPath/$id").with(user(USER)))
            .andExpect(jsonPath("$.name").value("after"))
            .andExpect(jsonPath("$.icon").value("icon.finance.savings"))
    }

    @Test
    fun `a rename keeps the currency the client cannot send`() {
        val id = createdId(currency = "CZK")

        mvc.perform(
            put("$accountsPath/$id").with(user(USER)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"name":"renamed"}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.currency").value("CZK"))
    }

    @Test
    fun `archives an account with DELETE and restores it`() {
        val id = createdId()

        // DELETE means "make it go away as far as the model allows": an account is archived,
        // never deleted (§4.8), and POST /restore is the way back. Each answers with the account,
        // so a client needs no second request to render the change.
        mvc.perform(delete("$accountsPath/$id").with(user(USER)).with(csrf()))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.archived").value(true))
        mvc.perform(get("$accountsPath/$id").with(user(USER)))
            .andExpect(jsonPath("$.archived").value(true))

        mvc.perform(post("$accountsPath/$id/restore").with(user(USER)).with(csrf()))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.archived").value(false))
        mvc.perform(get("$accountsPath/$id").with(user(USER)))
            .andExpect(jsonPath("$.archived").value(false))
    }

    @Test
    fun `returns 404 for an account that does not exist`() {
        mvc.perform(get("$accountsPath/${UUID.randomUUID()}").with(user(USER)))
            .andExpect(status().isNotFound)
    }

    @Test
    fun `returns 404 for an account in another workspace`() {
        val id = createdId()
        val other = TestWorkspaces.create(workspaceDAO, usersDAO, name = "other-workspace")

        mvc.perform(get("/api/v1/workspaces/$other/accounts/$id").with(user(USER)))
            .andExpect(status().isNotFound)
    }

    @Test
    fun `rejects a name outside the permitted pattern`() {
        val id = createdId()

        mvc.perform(createRequest(body(name = "bad\u200Cname")))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("name"))
        mvc.perform(renameRequest(id, "bad\u200Cname"))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("name"))
    }

    @Test
    fun `takes a name of 60 code points and refuses one of 61, on create and rename`() {
        val id = createdId(name = NameExamples.LONGEST)

        mvc.perform(renameRequest(id, NameExamples.LONGEST))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.name").value(NameExamples.LONGEST))
        mvc.perform(createRequest(body(name = NameExamples.TOO_LONG)))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("name"))
        mvc.perform(renameRequest(id, NameExamples.TOO_LONG))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("name"))
    }

    @Test
    fun `rejects a currency that is not an ISO code`() {
        // "eur" fails the DTO pattern; "ZZZ" passes it and fails in the service.
        mvc.perform(createRequest("""{"name":"cash","currency":"eur"}"""))
            .andExpect(status().isBadRequest)
        mvc.perform(createRequest("""{"name":"cash","currency":"ZZZ"}"""))
            .andExpect(status().isBadRequest)

        assertEquals(0, count())
    }

    @Test
    fun `rejects an unauthenticated caller on every endpoint`() {
        val id = createdId()

        mvc.perform(post(accountsPath).contentType(MediaType.APPLICATION_JSON).content(body()))
            .andExpect(status().isUnauthorized)
        mvc.perform(get(accountsPath)).andExpect(status().isUnauthorized)
        mvc.perform(get("$accountsPath/$id")).andExpect(status().isUnauthorized)
        mvc.perform(
            put("$accountsPath/$id").contentType(MediaType.APPLICATION_JSON).content("""{"name":"x"}""")
        ).andExpect(status().isUnauthorized)
        mvc.perform(delete("$accountsPath/$id")).andExpect(status().isUnauthorized)
        mvc.perform(post("$accountsPath/$id/restore")).andExpect(status().isUnauthorized)

        assertEquals(1, count(), "nothing may be written for an unauthenticated caller")
    }

    // ------------------------------------------------------------------ initial balance (1.9)

    @Test
    fun `an initial balance in the request becomes the account's first anchor`() {
        val id = createdId(body = body(initialBalance = "1500.0000"))

        // The anchor is reachable where a client would look for it — under the account.
        mvc.perform(get("$accountsPath/$id/balance-anchors").with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.items.length()").value(1))
            .andExpect(jsonPath("$.items[0].accountId").value(id.toString()))
            .andExpect(jsonPath("$.items[0].value").value(1500.0000))
    }

    @Test
    fun `an account created without an initial balance has no anchor`() {
        val id = createdId()

        // Omitted is not zero, so the field being absent from the body must write nothing.
        mvc.perform(get("$accountsPath/$id/balance-anchors").with(user(USER)))
            .andExpect(jsonPath("$.items.length()").value(0))
    }

    @Test
    fun `an explicit zero initial balance is an anchor`() {
        val id = createdId(body = body(initialBalance = "0"))

        mvc.perform(get("$accountsPath/$id/balance-anchors").with(user(USER)))
            .andExpect(jsonPath("$.items.length()").value(1))
            .andExpect(jsonPath("$.items[0].value").value(0))
    }

    @Test
    fun `a rejected account leaves no anchor behind`() {
        mvc.perform(createRequest(body(currency = "ZZZ", initialBalance = "100.0000")))
            .andExpect(status().isBadRequest)

        assertEquals(0, count())
        assertEquals(0, anchorCount())
    }

    @Test
    fun `answers with touchedAt, the same on a write and on a read`() {
        val created = mvc.perform(createRequest()).andExpect(status().isCreated).andReturn().response.contentAsString
        val touchedAt = touchedAtOf(created)

        mvc.perform(get("$accountsPath/${idOf(created)}").with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.touchedAt").value(touchedAt))
    }

    @Test
    fun `answers touchedAt null for an account nothing has written to`() {
        // Seeded without an event, as an imported account is until its first write
        val id = TestWorkspaces.seedAccount(accountDAO, workspaceId)

        mvc.perform(get("$accountsPath/$id").with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.touchedAt").value(nullValue()))
    }

    private fun touchedAtOf(json: String): String = Regex("\"touchedAt\"\\s*:\\s*\"([^\"]+)\"").find(json)!!.groupValues[1]

    private fun anchorCount() = jdbc.sql("SELECT count(*) FROM t_balance_anchors").query(Int::class.java).single()

    private fun createRequest(body: String = body()) = post(accountsPath)
        .param("timeZone", CALLER_ZONE.id)
        .with(user(USER))
        .with(csrf())
        .contentType(MediaType.APPLICATION_JSON)
        .content(body)

    private fun renameRequest(id: UUID, name: String) = put("$accountsPath/$id").with(user(USER)).with(csrf())
        .contentType(MediaType.APPLICATION_JSON)
        .content("""{"name":"$name"}""")

    private fun body(
        name: String = "account",
        currency: String = "EUR",
        icon: String? = null,
        initialBalance: String? = null,
        id: UUID? = null,
    ): String {
        val fields = mutableListOf(""""name":"$name""" + '"', """"currency":"$currency""" + '"')
        if (id != null) fields += """"id":"$id""" + '"'
        if (icon != null) fields += """"icon":"$icon""" + '"'
        if (initialBalance != null) fields += """"initialBalance":$initialBalance"""
        return fields.joinToString(",", "{", "}")
    }

    private fun createdId(
        name: String = "account",
        currency: String = "EUR",
        icon: String? = null,
        body: String = body(name, currency, icon),
    ): UUID = idOf(
        mvc.perform(createRequest(body))
            .andExpect(status().isCreated).andReturn().response.contentAsString
    )

    private fun count() = jdbc.sql("SELECT count(*) FROM t_accounts").query(Int::class.java).single()

    private fun idOf(json: String): UUID = UUID.fromString(Regex("\"id\"\\s*:\\s*\"([^\"]+)\"").find(json)!!.groupValues[1])

    private companion object {
        val USER = TestWorkspaces.TEST_SUBJECT
    }
}

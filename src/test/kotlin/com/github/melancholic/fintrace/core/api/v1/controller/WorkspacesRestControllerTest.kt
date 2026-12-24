package com.github.melancholic.fintrace.core.api.v1.controller

import com.github.melancholic.fintrace.core.TestWorkspaces
import com.github.melancholic.fintrace.core.TestcontainersConfiguration
import com.github.melancholic.fintrace.core.api.v1.dto.CreateWorkspaceRequest
import com.github.melancholic.fintrace.core.dao.WorkspaceDAO
import com.github.melancholic.fintrace.core.validation.NameExamples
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
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.*
import java.net.URI
import java.time.LocalDateTime
import java.util.*
import kotlin.test.assertEquals

/**
 * The HTTP contract for `/api/v1/workspaces`.
 *
 * Runs the real filter chain against a real Postgres, so routing, serialisation, bean validation
 * and security are all exercised — none of which a standalone controller test would reach.
 */
@Import(TestcontainersConfiguration::class)
@SpringBootTest
@AutoConfigureMockMvc
class WorkspacesRestControllerTest(
    @Autowired private val mvc: MockMvc,
    @Autowired private val jdbc: JdbcClient,
    @Autowired private val workspaceDAO: WorkspaceDAO,
) {

    @BeforeEach
    fun clean() {
        TestWorkspaces.reset(jdbc)
    }

    @Test
    fun `creates a workspace and returns its state`() {
        mvc.perform(createRequest())
            .andExpect(status().isCreated)
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
            .andExpect(jsonPath("$.id").exists())
            .andExpect(jsonPath("$.name").value("budget"))
            .andExpect(jsonPath("$.status").value("NEW"))
            .andExpect(jsonPath("$.version").value(0))
            .andExpect(jsonPath("$.createdAt").exists())
    }

    @Test
    fun `points the Location header at the created workspace`() {
        val response = mvc.perform(createRequest()).andExpect(status().isCreated).andReturn().response
        val location = URI.create(response.getHeader("Location")!!).path

        assertEquals("$WORKSPACES_PATH/${idOf(response.contentAsString)}", location)

        // A Location header is only useful if it resolves — follow it.
        mvc.perform(get(location).with(user(USER))).andExpect(status().isOk)
    }

    @Test
    fun `returns a new workspace in NEW, owned by the caller`() {
        val id = createdId()

        mvc.perform(get("$WORKSPACES_PATH/$id").with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.id").value(id.toString()))
            .andExpect(jsonPath("$.name").value("budget"))
            .andExpect(jsonPath("$.defaultCurrency").value("EUR"))
            .andExpect(jsonPath("$.status").value("NEW"))
            .andExpect(jsonPath("$.version").value(0))
            .andExpect(jsonPath("$.deletedAt").doesNotExist())
    }

    @Test
    fun `lists the caller's workspaces`() {
        val mine = createdId()
        workspaceDAO.create(otherUser(), CreateWorkspaceRequest("theirs", "USD"))

        mvc.perform(get(WORKSPACES_PATH).with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.items.length()").value(1))
            .andExpect(jsonPath("$.items[0].id").value(mine.toString()))
    }

    @Test
    fun `lists every workspace in one answer, with no page`() {
        repeat(11) { createdId(name = "ws-$it") }

        mvc.perform(get(WORKSPACES_PATH).with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.items.length()").value(11))
            .andExpect(jsonPath("$.page").doesNotExist())
    }

    @Test
    fun `hides archived workspaces unless asked for them`() {
        val archived = archivedWorkspace()
        val inUse = createdId()

        mvc.perform(get(WORKSPACES_PATH).with(user(USER)))
            .andExpect(jsonPath("$.items.length()").value(1))
            .andExpect(jsonPath("$.items[0].id").value(inUse.toString()))
        mvc.perform(get("$WORKSPACES_PATH?includeArchived=true").with(user(USER)))
            .andExpect(jsonPath("$.items.length()").value(2))
            .andExpect(jsonPath("$.items[1].id").value(archived.toString()))
    }

    @Test
    fun `lists the workspaces in use before the archived, each newest first`() {
        val olderInUse = createdId().also { createdOn(it, day = 1) }
        val olderArchived = archivedWorkspace().also { createdOn(it, day = 2) }
        val newerInUse = createdId().also { createdOn(it, day = 3) }
        val newerArchived = archivedWorkspace().also { createdOn(it, day = 4) }

        mvc.perform(get("$WORKSPACES_PATH?includeArchived=true").with(user(USER)))
            .andExpect(jsonPath("$.items[0].id").value(newerInUse.toString()))
            .andExpect(jsonPath("$.items[1].id").value(olderInUse.toString()))
            .andExpect(jsonPath("$.items[2].id").value(newerArchived.toString()))
            .andExpect(jsonPath("$.items[3].id").value(olderArchived.toString()))
    }

    @Test
    fun `breaks a tie on the creation time by id`() {
        val ids = List(2) { createdId().also { id -> createdOn(id, day = 1) } }.map { it.toString() }

        mvc.perform(get(WORKSPACES_PATH).with(user(USER)))
            .andExpect(jsonPath("$.items[0].id").value(ids.max()))
            .andExpect(jsonPath("$.items[1].id").value(ids.min()))
    }

    @Test
    fun `hides a workspace owned by someone else`() {
        val theirs = workspaceDAO.create(otherUser(), CreateWorkspaceRequest("theirs", "USD"))

        // 404 rather than 403: an id the caller cannot reach is indistinguishable from one that
        // does not exist, so nothing is disclosed by the status.
        mvc.perform(get("$WORKSPACES_PATH/$theirs").with(user(USER)))
            .andExpect(status().isNotFound)
    }

    @Test
    fun `returns 404 for a workspace that does not exist`() {
        mvc.perform(get("$WORKSPACES_PATH/${UUID.randomUUID()}").with(user(USER)))
            .andExpect(status().isNotFound)
    }

    @Test
    fun `edits a workspace and returns the new state`() {
        val id = createdId()

        // The response carries the bumped version, so a client can chain a second conditional
        // write without a fetch in between.
        mvc.perform(editRequest(id, body = """{"version":0,"workspaceName":"renamed"}"""))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.name").value("renamed"))
            .andExpect(jsonPath("$.defaultCurrency").value("EUR"))
            .andExpect(jsonPath("$.version").value(1))

        mvc.perform(get("$WORKSPACES_PATH/$id").with(user(USER)))
            .andExpect(jsonPath("$.name").value("renamed"))
            .andExpect(jsonPath("$.version").value(1))
    }

    @Test
    fun `an edit with no fields still counts as a write`() {
        val id = createdId()

        // The client asserted a state, so the version moves and the stored values do not — the
        // same call on operations appends an event rather than being swallowed (§4.4).
        mvc.perform(editRequest(id, body = """{"version":0}"""))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.version").value(1))
            .andExpect(jsonPath("$.name").value("budget"))
            .andExpect(jsonPath("$.defaultCurrency").value("EUR"))
    }

    @Test
    fun `an edit with no fields still checks the version`() {
        val id = createdId()
        mvc.perform(editRequest(id, body = """{"version":0,"workspaceName":"renamed"}"""))
            .andExpect(status().isOk)

        mvc.perform(editRequest(id, body = """{"version":0}"""))
            .andExpect(status().isConflict)
            .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"))
    }

    @Test
    fun `rejects an edit with a stale version`() {
        val id = createdId()
        mvc.perform(editRequest(id, body = """{"version":0,"workspaceName":"first"}"""))
            .andExpect(status().isOk)

        // The losing write is refused as a conflict, and the winning value stays.
        mvc.perform(editRequest(id, body = """{"version":0,"workspaceName":"second"}"""))
            .andExpect(status().isConflict)
            .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"))

        mvc.perform(get("$WORKSPACES_PATH/$id").with(user(USER)))
            .andExpect(jsonPath("$.name").value("first"),)
    }

    @Test
    fun `rejects an edit with a negative version`() {
        val id = createdId()

        mvc.perform(editRequest(id, body = """{"version":-1,"workspaceName":"renamed"}"""))
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `rejects an edit with no version at all`() {
        val id = createdId()

        // The version is what makes a concurrent edit detectable; a client must not be able to
        // opt out of it by omitting the field.
        mvc.perform(editRequest(id, body = """{"workspaceName":"renamed"}"""))
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `rejects a name outside the permitted pattern`() {
        val id = createdId()

        mvc.perform(createRequest(createBody(name = "bad\u200Cname")))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("workspaceName"))
        mvc.perform(editRequest(id, body = """{"version":0,"workspaceName":"bad\u200Cname"}"""))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("workspaceName"))
    }

    @Test
    fun `takes a name of 60 code points and refuses one of 61, on create and edit`() {
        val id = createdId(name = NameExamples.LONGEST)

        mvc.perform(editRequest(id, body = """{"version":0,"workspaceName":"${NameExamples.LONGEST}"}"""))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.name").value(NameExamples.LONGEST))
        mvc.perform(createRequest(createBody(name = NameExamples.TOO_LONG)))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("workspaceName"))
        mvc.perform(editRequest(id, body = """{"version":1,"workspaceName":"${NameExamples.TOO_LONG}"}"""))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("workspaceName"))
    }

    @Test
    fun `rejects a blank name`() {
        mvc.perform(createRequest(body = """{"workspaceName":"","defaultCurrency":"EUR"}"""))
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `rejects a currency that is not an ISO code`() {
        mvc.perform(createRequest(body = """{"workspaceName":"budget","defaultCurrency":"eur"}"""))
            .andExpect(status().isBadRequest)
        mvc.perform(createRequest(body = """{"workspaceName":"budget","defaultCurrency":"EURO"}"""))
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `archives and unarchives a workspace`() {
        val id = activeWorkspace()

        // Both transitions answer with the workspace, so the caller sees the new status and the
        // version it must send next.
        mvc.perform(post("$WORKSPACES_PATH/$id/archive?version=0").with(user(USER)).with(csrf()))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.status").value("ARCHIVED"))
            .andExpect(jsonPath("$.version").value(1))
        mvc.perform(get("$WORKSPACES_PATH/$id").with(user(USER)))
            .andExpect(jsonPath("$.status").value("ARCHIVED"))

        mvc.perform(delete("$WORKSPACES_PATH/$id/archive?version=1").with(user(USER)).with(csrf()))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.status").value("ACTIVE"))
            .andExpect(jsonPath("$.version").value(2))
        mvc.perform(get("$WORKSPACES_PATH/$id").with(user(USER)))
            .andExpect(jsonPath("$.status").value("ACTIVE"))
    }

    @Test
    fun `archive and unarchive require the version`() {
        val id = activeWorkspace()

        mvc.perform(post("$WORKSPACES_PATH/$id/archive").with(user(USER)).with(csrf()))
            .andExpect(status().isBadRequest)
        mvc.perform(delete("$WORKSPACES_PATH/$id/archive").with(user(USER)).with(csrf()))
            .andExpect(status().isBadRequest)
        assertEquals("ACTIVE", statusOf(id))
    }

    @Test
    fun `archive and unarchive refuse a stale version`() {
        val id = activeWorkspace()
        mvc.perform(editRequest(id, """{"version":0,"workspaceName":"renamed"}""")).andExpect(status().isOk)

        mvc.perform(post("$WORKSPACES_PATH/$id/archive?version=0").with(user(USER)).with(csrf()))
            .andExpect(status().isConflict)
            .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"))
        assertEquals("ACTIVE", statusOf(id))

        mvc.perform(post("$WORKSPACES_PATH/$id/archive?version=1").with(user(USER)).with(csrf()))
            .andExpect(status().isOk)
        mvc.perform(delete("$WORKSPACES_PATH/$id/archive?version=1").with(user(USER)).with(csrf()))
            .andExpect(status().isConflict)
            .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"))
        assertEquals("ARCHIVED", statusOf(id))
    }

    @Test
    fun `a repeated archive answers 200 on its first version, and bumps nothing`() {
        val id = activeWorkspace()
        mvc.perform(post("$WORKSPACES_PATH/$id/archive?version=0").with(user(USER)).with(csrf()))
            .andExpect(status().isOk)

        mvc.perform(post("$WORKSPACES_PATH/$id/archive?version=0").with(user(USER)).with(csrf()))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.status").value("ARCHIVED"))
            .andExpect(jsonPath("$.version").value(1))
    }

    @Test
    fun `deletes a workspace and hides it afterwards`() {
        val id = createdId()

        mvc.perform(delete("$WORKSPACES_PATH/$id?version=0").with(user(USER)).with(csrf()))
            .andExpect(status().isNoContent)

        mvc.perform(get("$WORKSPACES_PATH/$id").with(user(USER)))
            .andExpect(status().isNotFound)
        mvc.perform(get("$WORKSPACES_PATH?includeArchived=true").with(user(USER)))
            .andExpect(jsonPath("$.items.length()").value(0))
    }

    @Test
    fun `rejects a delete carrying a stale version`() {
        val id = createdId()
        mvc.perform(editRequest(id, body = """{"version":0,"workspaceName":"renamed"}"""))
            .andExpect(status().isOk)

        mvc.perform(delete("$WORKSPACES_PATH/$id?version=0").with(user(USER)).with(csrf()))
            .andExpect(status().isConflict)
            .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"))

        mvc.perform(get("$WORKSPACES_PATH/$id").with(user(USER))).andExpect(status().isOk)
    }

    @Test
    fun `rejects a delete with no version at all`() {
        val id = createdId()

        // Deletion is terminal, so it must not be reachable by omitting the guard.
        mvc.perform(delete("$WORKSPACES_PATH/$id").with(user(USER)).with(csrf()))
            .andExpect(status().isBadRequest)

        mvc.perform(get("$WORKSPACES_PATH/$id").with(user(USER))).andExpect(status().isOk)
    }

    @Test
    fun `rejects unauthenticated access to every endpoint`() {
        val id = createdId()

        mvc.perform(post(WORKSPACES_PATH).contentType(MediaType.APPLICATION_JSON).content(createBody()))
            .andExpect(status().isUnauthorized)
        mvc.perform(get(WORKSPACES_PATH)).andExpect(status().isUnauthorized)
        mvc.perform(get("$WORKSPACES_PATH/$id")).andExpect(status().isUnauthorized)
        mvc.perform(
            put("$WORKSPACES_PATH/$id").contentType(MediaType.APPLICATION_JSON)
                .content("""{"version":0,"workspaceName":"renamed"}""")
        ).andExpect(status().isUnauthorized)
        mvc.perform(delete("$WORKSPACES_PATH/$id?version=0")).andExpect(status().isUnauthorized)

        assertEquals(1, count(), "nothing may be created or removed for an unauthenticated caller")
    }

    @Test
    fun `answers with touchedAt, set at creation and the same on a read`() {
        val created = mvc.perform(createRequest()).andExpect(status().isCreated).andReturn().response.contentAsString
        val touchedAt = Regex("\"touchedAt\"\\s*:\\s*\"([^\"]+)\"").find(created)!!.groupValues[1]

        mvc.perform(get(WORKSPACES_PATH).with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.items[0].touchedAt").value(touchedAt))
    }

    private fun createRequest(body: String = createBody()) = post(WORKSPACES_PATH)
        .with(user(USER))
        .with(csrf())
        .contentType(MediaType.APPLICATION_JSON)
        .content(body)

    private fun editRequest(id: UUID, body: String) = put("$WORKSPACES_PATH/$id")
        .with(user(USER))
        .with(csrf())
        .contentType(MediaType.APPLICATION_JSON)
        .content(body)

    private fun createBody(name: String = "budget", currency: String = "EUR") =
        """{"workspaceName":"$name","defaultCurrency":"$currency"}"""

    private fun createdId(name: String = "budget"): UUID =
        idOf(mvc.perform(createRequest(createBody(name))).andExpect(status().isCreated).andReturn().response.contentAsString)

    /** Until task 1.4 adds `NEW → ACTIVE`, the status can only be moved directly. */
    private fun activeWorkspace(): UUID = createdId().also {
        jdbc.sql("UPDATE t_workspaces SET status = 'ACTIVE' WHERE id = :id").param("id", it).update()
    }

    private fun archivedWorkspace(): UUID = activeWorkspace().also {
        mvc.perform(post("$WORKSPACES_PATH/$it/archive?version=0").with(user(USER)).with(csrf()))
            .andExpect(status().isOk)
    }

    private fun statusOf(id: UUID): String =
        jdbc.sql("SELECT status FROM t_workspaces WHERE id = :id").param("id", id).query(String::class.java).single()

    private fun createdOn(id: UUID, day: Int) {
        jdbc.sql("UPDATE t_workspaces SET created_at = :createdAt WHERE id = :id")
            .param("createdAt", LocalDateTime.of(2026, 1, day, 0, 0))
            .param("id", id)
            .update()
    }

    private fun otherUser(): UUID {
        jdbc.sql(
            """
			INSERT INTO t_users (id, external_id, username, created_at)
			VALUES (:id, 'stub:someone-else', 'someone-else', :createdAt)
			ON CONFLICT (external_id) DO NOTHING
			"""
        )
            .param("id", UUID.randomUUID())
            .param("createdAt", LocalDateTime.now())
            .update()

        return jdbc.sql("SELECT id FROM t_users WHERE external_id = 'stub:someone-else'")
            .query(UUID::class.java).single()
    }

    private fun count() = jdbc.sql("SELECT count(*) FROM t_workspaces WHERE status <> 'DELETED'")
        .query(Int::class.java).single()

    private fun idOf(json: String): UUID = UUID.fromString(Regex("\"id\"\\s*:\\s*\"([^\"]+)\"").find(json)!!.groupValues[1])

    private companion object {
        val USER = TestWorkspaces.TEST_SUBJECT
        const val WORKSPACES_PATH = "/api/v1/workspaces"
    }
}

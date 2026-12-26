package com.github.melancholic.fintrace.core.api.v1.controller

import com.github.melancholic.fintrace.core.TestWorkspaces
import com.github.melancholic.fintrace.core.TestcontainersConfiguration
import com.github.melancholic.fintrace.core.api.v1.dto.CreateWorkspaceRequest
import com.github.melancholic.fintrace.core.dao.UsersDAO
import com.github.melancholic.fintrace.core.dao.WorkspaceDAO
import com.github.melancholic.fintrace.core.facade.WorkspaceFacade
import com.github.melancholic.fintrace.core.util.UUIDv7Generator
import com.github.melancholic.fintrace.core.validation.NameExamples
import org.hamcrest.Matchers.containsInAnyOrder
import org.hamcrest.Matchers.hasItem
import org.hamcrest.Matchers.nullValue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.test.context.support.WithMockUser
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
 * The HTTP contract for `/api/v1/workspaces/{workspaceId}/categories`.
 *
 * The workspace is created through its facade rather than the DAO fixture, because seeding the four
 * system categories is part of creating one — and half of what this endpoint returns is that seed.
 */
@Import(TestcontainersConfiguration::class)
@SpringBootTest
@AutoConfigureMockMvc
@WithMockUser(username = TestWorkspaces.TEST_SUBJECT)
class CategoriesRestControllerTest(
    @Autowired private val mvc: MockMvc,
    @Autowired private val jdbc: JdbcClient,
    @Autowired private val workspaceFacade: WorkspaceFacade,
    @Autowired private val workspaceDAO: WorkspaceDAO,
    @Autowired private val usersDAO: UsersDAO,
) {

    private lateinit var workspaceId: UUID
    private val categoriesPath get() = "/api/v1/workspaces/$workspaceId/categories"

    @BeforeEach
    fun clean() {
        TestWorkspaces.reset(jdbc)
        workspaceId = workspaceFacade.createWorkspace(CreateWorkspaceRequest("categories-api", "EUR")).id
    }

    @Test
    fun `lists the seeded system categories in one answer, with no page`() {
        mvc.perform(get(categoriesPath).with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.items.length()").value(4))
            .andExpect(jsonPath("$.page").doesNotExist())
            .andExpect(
                jsonPath(
                    "$.items[*].systemCode",
                    containsInAnyOrder("INCOME_ROOT", "INCOME_OTHERS", "EXPENSE_ROOT", "EXPENSE_OTHERS"),
                )
            )
    }

    @Test
    fun `creates a category and returns its state`() {
        // kind is absent from the request: it comes from the branch (§4.7), so the response is the
        // first place a client learns it.
        mvc.perform(createRequest(parent = expenseRootId(), name = "Food", icon = "icon.food.fast-food"))
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.id").exists())
            .andExpect(jsonPath("$.name").value("Food"))
            .andExpect(jsonPath("$.icon").value("icon.food.fast-food"))
            .andExpect(jsonPath("$.kind").value("EXPENSE"))
            .andExpect(jsonPath("$.archived").value(false))
            .andExpect(jsonPath("$.systemCode").value(nullValue()))
            .andExpect(jsonPath("$.parentId").value(expenseRootId().toString()))
    }

    @Test
    fun `keeps the caller's id and answers a repeat with ID_TAKEN even when the parent was archived since`() {
        val id = UUIDv7Generator().nextUUID()
        val food = createdId(parent = expenseRootId(), name = "Food")
        mvc.perform(createRequest(parent = food, name = "Cafes", id = id))
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.id").value(id.toString()))
        jdbc.sql("UPDATE t_categories SET archived = true WHERE id = :id").param("id", food).update()
        val before = count()

        mvc.perform(createRequest(parent = food, name = "Cafes", id = id))
            .andExpect(status().isConflict)
            .andExpect(jsonPath("$.code").value("ID_TAKEN"))

        assertEquals(before, count())
    }

    @Test
    fun `points the Location header at the created category`() {
        val response = mvc.perform(createRequest(parent = expenseRootId(), name = "Food"))
            .andExpect(status().isCreated).andReturn().response
        val location = URI.create(response.getHeader("Location")!!).path

        assertEquals("$categoriesPath/${idOf(response.contentAsString)}", location)
        mvc.perform(get(location).with(user(USER))).andExpect(status().isOk)
    }

    @Test
    fun `renames a category`() {
        val food = createdId(parent = expenseRootId(), name = "Food")

        mvc.perform(reviseRequest(food, parent = expenseRootId(), name = "Dining", icon = "icon.food.restaurant"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.name").value("Dining"))
            .andExpect(jsonPath("$.icon").value("icon.food.restaurant"))
            .andExpect(jsonPath("$.kind").value("EXPENSE"))
    }

    @Test
    fun `refuses an icon outside the set, naming the field`() {
        mvc.perform(createRequest(parent = expenseRootId(), name = "Food", icon = "no-such-icon"))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("icon"))
    }

    @Test
    fun `moves a category by changing its parent`() {
        val food = createdId(parent = expenseRootId(), name = "Food")
        val groceries = createdId(parent = expenseRootId(), name = "Groceries")

        // A move is a revision that carries a different parent — there is no separate endpoint.
        mvc.perform(reviseRequest(groceries, parent = food, name = "Groceries"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.parentId").value(food.toString()))
    }

    @Test
    fun `archives a category with DELETE and restores it`() {
        val food = createdId(parent = expenseRootId(), name = "Food")

        mvc.perform(delete("$categoriesPath/$food").with(user(USER)).with(csrf()))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.archived").value(true))

        mvc.perform(post("$categoriesPath/$food/restore").with(user(USER)).with(csrf()))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.archived").value(false))
    }

    @Test
    fun `restores an archived branch from the top down, refusing a child before its parent`() {
        val food = createdId(parent = expenseRootId(), name = "Food")
        val cafes = createdId(parent = food, name = "Cafes")
        mvc.perform(delete("$categoriesPath/$food").with(user(USER)).with(csrf())).andExpect(status().isOk)

        // Live under an archived parent it would have nowhere to show in the tree (§4.7)
        mvc.perform(post("$categoriesPath/$cafes/restore").with(user(USER)).with(csrf()))
            .andExpect(status().isConflict)
            .andExpect(jsonPath("$.code").value("CATEGORY_ARCHIVED"))

        // One category, never its subtree: Cafes stays archived until restored itself
        mvc.perform(post("$categoriesPath/$food/restore").with(user(USER)).with(csrf()))
            .andExpect(status().isOk)
        mvc.perform(get("$categoriesPath/$cafes").with(user(USER)))
            .andExpect(jsonPath("$.archived").value(true))

        mvc.perform(post("$categoriesPath/$cafes/restore").with(user(USER)).with(csrf()))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.archived").value(false))
    }

    @Test
    fun `hides archived categories from the listing by default`() {
        val food = createdId(parent = expenseRootId(), name = "Food")
        createdId(parent = food, name = "Groceries")
        mvc.perform(delete("$categoriesPath/$food").with(user(USER)).with(csrf()))

        // Archiving cascaded to Groceries, so both disappear from the default listing while the
        // four system categories remain.
        mvc.perform(get(categoriesPath).with(user(USER)))
            .andExpect(jsonPath("$.items.length()").value(4))
        mvc.perform(get("$categoriesPath?includeArchived=true").with(user(USER)))
            .andExpect(jsonPath("$.items.length()").value(6))
    }

    @Test
    fun `an archived category is still fetchable by id`() {
        val food = createdId(parent = expenseRootId(), name = "Food")
        mvc.perform(delete("$categoriesPath/$food").with(user(USER)).with(csrf()))

        // Historical operations still reference it, so a report must be able to resolve its name.
        mvc.perform(get("$categoriesPath/$food").with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.name").value("Food"))
            .andExpect(jsonPath("$.archived").value(true))
    }

    @Test
    fun `returns 404 for a category that does not exist`() {
        mvc.perform(get("$categoriesPath/${UUID.randomUUID()}").with(user(USER)))
            .andExpect(status().isNotFound)
    }

    @Test
    fun `returns 404 for a category in another workspace`() {
        // Before the first MockMvc call: the filter chain clears the security context after each
        // request, so a direct facade call afterwards would have no authenticated caller.
        val other = workspaceFacade.createWorkspace(CreateWorkspaceRequest("other-workspace", "EUR")).id
        val food = createdId(parent = expenseRootId(), name = "Food")

        mvc.perform(get("/api/v1/workspaces/$other/categories/$food").with(user(USER)))
            .andExpect(status().isNotFound)
    }

    @Test
    fun `rejects a name outside the permitted pattern`() {
        val food = createdId(parent = expenseRootId(), name = "Food")

        mvc.perform(createRequest(parent = expenseRootId(), name = "bad\u200Cname"))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("name"))
        mvc.perform(reviseRequest(food, parent = expenseRootId(), name = "bad\u200Cname"))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("name"))
    }

    @Test
    fun `takes a name of 60 code points and refuses one of 61, on create and revise`() {
        val id = createdId(parent = expenseRootId(), name = NameExamples.LONGEST)

        mvc.perform(reviseRequest(id, parent = expenseRootId(), name = NameExamples.LONGEST))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.name").value(NameExamples.LONGEST))
        mvc.perform(createRequest(parent = expenseRootId(), name = NameExamples.TOO_LONG))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("name"))
        mvc.perform(reviseRequest(id, parent = expenseRootId(), name = NameExamples.TOO_LONG))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("name"))
    }

    @Test
    fun `rejects a create with no parent`() {
        // Only the seed may seed a root; a client cannot make one.
        mvc.perform(
            post(categoriesPath).with(user(USER)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"name":"Rootish"}""")
        ).andExpect(status().isBadRequest)
    }

    @Test
    fun `rejects modifying a system category`() {
        val root = expenseRootId()

        mvc.perform(reviseRequest(root, parent = root, name = "Spending"))
            .andExpect(status().is4xxClientError)
        mvc.perform(delete("$categoriesPath/$root").with(user(USER)).with(csrf()))
            .andExpect(status().is4xxClientError)

        mvc.perform(get("$categoriesPath/$root").with(user(USER)))
            .andExpect(jsonPath("$.archived").value(false))
    }

    @Test
    fun `rejects a move that would create a cycle`() {
        val food = createdId(parent = expenseRootId(), name = "Food")
        val groceries = createdId(parent = food, name = "Groceries")

        mvc.perform(reviseRequest(food, parent = groceries, name = "Food"))
            .andExpect(status().is4xxClientError)

        mvc.perform(get("$categoriesPath/$food").with(user(USER)))
            .andExpect(jsonPath("$.parentId").value(expenseRootId().toString()))
    }

    @Test
    fun `rejects a move across branches`() {
        val food = createdId(parent = expenseRootId(), name = "Food")

        mvc.perform(reviseRequest(food, parent = incomeRootId(), name = "Food"))
            .andExpect(status().is4xxClientError)
    }

    @Test
    fun `rejects an unauthenticated caller on every endpoint`() {
        val food = createdId(parent = expenseRootId(), name = "Food")

        mvc.perform(post(categoriesPath).contentType(MediaType.APPLICATION_JSON).content(body(expenseRootId(), "X")))
            .andExpect(status().isUnauthorized)
        mvc.perform(get(categoriesPath)).andExpect(status().isUnauthorized)
        mvc.perform(get("$categoriesPath/$food")).andExpect(status().isUnauthorized)
        mvc.perform(
            put("$categoriesPath/$food").contentType(MediaType.APPLICATION_JSON).content(body(expenseRootId(), "X"))
        ).andExpect(status().isUnauthorized)
        mvc.perform(delete("$categoriesPath/$food")).andExpect(status().isUnauthorized)
        mvc.perform(post("$categoriesPath/$food/restore")).andExpect(status().isUnauthorized)

        assertEquals(5, count(), "four seeded plus Food; nothing written for an unauthenticated caller")
    }

    // ---------------------------------------------------------------- POST /tree (4.32)

    @Test
    fun `creates a tree and answers it nested, in the request's order`() {
        val body = """
            {"nodes":[
              {"parentId":"${expenseRootId()}","name":"Food","icon":"icon.food.groceries",
               "children":[{"name":"Cafe","icon":"icon.food.cafe"},{"name":"Shop","children":[{"name":"Bakery"}]}]},
              {"parentId":"${incomeRootId()}","name":"Salary"}
            ]}
        """
        mvc.perform(treeRequest(body))
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.items.length()").value(2))
            .andExpect(jsonPath("$.items[0].category.name").value("Food"))
            .andExpect(jsonPath("$.items[0].category.id").exists())
            .andExpect(jsonPath("$.items[0].category.kind").value("EXPENSE"))
            .andExpect(jsonPath("$.items[0].category.icon").value("icon.food.groceries"))
            .andExpect(jsonPath("$.items[0].children[0].category.name").value("Cafe"))
            .andExpect(jsonPath("$.items[0].children[0].category.icon").value("icon.food.cafe"))
            .andExpect(jsonPath("$.items[0].children[1].children[0].category.name").value("Bakery"))
            .andExpect(jsonPath("$.items[0].children[1].children[0].category.kind").value("EXPENSE"))
            .andExpect(jsonPath("$.items[1].category.kind").value("INCOME"))
            .andExpect(jsonPath("$.items[1].children.length()").value(0))

        assertEquals(9, count(), "four seeded plus five")
    }

    @Test
    fun `refuses a blank child name in a tree, naming its path`() {
        mvc.perform(treeRequest("""{"nodes":[{"parentId":"${expenseRootId()}","name":"Food","children":[{"name":" "}]}]}"""))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[*].field", hasItem("nodes[0].children[0].name")))
        assertEquals(4, count())
    }

    @Test
    fun `refuses an invalid grandchild in a tree, naming its path`() {
        val body = """
            {"nodes":[{"parentId":"${expenseRootId()}","name":"Food",
              "children":[{"name":"Cafe","children":[{"name":"bad\u200Cname"}]}]}]}
        """
        mvc.perform(treeRequest(body))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[*].field", hasItem("nodes[0].children[0].children[0].name")))
        assertEquals(4, count())
    }

    @Test
    fun `takes 60 code point names at every level of a tree and refuses 61`() {
        fun tree(top: String, child: String) =
            """{"nodes":[{"parentId":"${expenseRootId()}","name":"$top","children":[{"name":"$child"}]}]}"""

        mvc.perform(treeRequest(tree(NameExamples.TOO_LONG, "Cafe")))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("nodes[0].name"))
        mvc.perform(treeRequest(tree("Food", NameExamples.TOO_LONG)))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("nodes[0].children[0].name"))
        assertEquals(4, count())

        mvc.perform(treeRequest(tree(NameExamples.LONGEST, "Dr. Smith")))
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.items[0].category.name").value(NameExamples.LONGEST))
            .andExpect(jsonPath("$.items[0].children[0].category.name").value("Dr. Smith"))
    }

    @Test
    fun `refuses an unknown icon on a grandchild, naming its path`() {
        val body = """
            {"nodes":[{"parentId":"${expenseRootId()}","name":"Food",
              "children":[{"name":"Cafe","children":[{"name":"Espresso","icon":"icon.no.such"}]}]}]}
        """
        mvc.perform(treeRequest(body))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
            .andExpect(jsonPath("$.errors[0].field").value("nodes[0].children[0].children[0].icon"))
        assertEquals(4, count())
    }

    @Test
    fun `refuses a tree under an Others with the conflict's code`() {
        val others = jdbc.sql("SELECT id FROM t_categories WHERE workspace_id = :ws AND system_code = 'EXPENSE_OTHERS'")
            .param("ws", workspaceId).query(UUID::class.java).single()
        mvc.perform(treeRequest("""{"nodes":[{"parentId":"$others","name":"Food"}]}"""))
            .andExpect(status().isConflict)
            .andExpect(jsonPath("$.code").value("CATEGORY_PARENT_REFUSED"))
        assertEquals(4, count())
    }

    @Test
    fun `refuses a tree under an unknown parent, naming it`() {
        mvc.perform(treeRequest("""{"nodes":[{"parentId":"${UUID.randomUUID()}","name":"Food"}]}"""))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("nodes[0].parentId"))
    }

    @Test
    fun `takes a tree of 200 categories and refuses one of 201`() {
        val root = expenseRootId()
        fun of(size: Int) = """{"nodes":[{"parentId":"$root","name":"Many","children":[${
            (1 until size).joinToString(",") { """{"name":"C$it"}""" }
        }]}]}"""

        mvc.perform(treeRequest(of(201)))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.errors[0].field").value("nodes"))
        assertEquals(4, count())

        mvc.perform(treeRequest(of(200))).andExpect(status().isCreated)
        assertEquals(204, count())
    }

    @Test
    fun `refuses an empty tree`() {
        mvc.perform(treeRequest("""{"nodes":[]}""")).andExpect(status().isBadRequest)
    }

    @Test
    fun `a tree in someone else's workspace is 404, in an archived one 409`() {
        val theirs = workspaceDAO.create(otherUser(), CreateWorkspaceRequest("theirs", "EUR"))
        val body = """{"nodes":[{"parentId":"${expenseRootId()}","name":"Food"}]}"""

        mvc.perform(treeRequest(body, "/api/v1/workspaces/$theirs/categories/tree"))
            .andExpect(status().isNotFound)

        jdbc.sql("UPDATE t_workspaces SET status = 'ARCHIVED' WHERE id = :id").param("id", workspaceId).update()
        mvc.perform(treeRequest(body))
            .andExpect(status().isConflict)
            .andExpect(jsonPath("$.code").value("WORKSPACE_READ_ONLY"))
    }

    private fun treeRequest(body: String, path: String = "$categoriesPath/tree") = post(path).with(user(USER)).with(csrf())
        .contentType(MediaType.APPLICATION_JSON)
        .content(body)

    private fun otherUser(): UUID {
        usersDAO.createIfAbsent("stub:someone-else", "someone-else")
        return usersDAO.getUserIdByExternalId("stub:someone-else").orElseThrow()
    }

    private fun createRequest(
        parent: UUID,
        name: String,
        icon: String? = null,
        id: UUID? = null,
    ) = post(categoriesPath).with(user(USER)).with(csrf())
        .contentType(MediaType.APPLICATION_JSON)
        .content(body(parent, name, icon, id))

    private fun reviseRequest(
        id: UUID,
        parent: UUID,
        name: String,
        icon: String? = null
    ) = put("$categoriesPath/$id").with(user(USER)).with(csrf())
        .contentType(MediaType.APPLICATION_JSON)
        .content(body(parent, name, icon))

    @Test
    fun `answers with touchedAt, the same on a write and on a read`() {
        val created = mvc.perform(createRequest(parent = expenseRootId(), name = "Food"))
            .andExpect(status().isCreated).andReturn().response.contentAsString
        val touchedAt = Regex("\"touchedAt\"\\s*:\\s*\"([^\"]+)\"").find(created)!!.groupValues[1]

        mvc.perform(get("$categoriesPath/${idOf(created)}").with(user(USER)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.touchedAt").value(touchedAt))
    }

    private fun body(
        parent: UUID,
        name: String,
        icon: String? = null,
        id: UUID? = null,
    ) = listOfNotNull(
        id?.let { """"id":"$it"""" },
        """"name":"$name"""",
        """"parentId":"$parent"""",
        icon?.let { """"icon":"$it"""" },
    ).joinToString(",", "{", "}")

    private fun createdId(parent: UUID, name: String): UUID = idOf(
        mvc.perform(createRequest(parent, name)).andExpect(status().isCreated).andReturn().response.contentAsString
    )

    private fun expenseRootId(): UUID = rootId("EXPENSE")

    private fun incomeRootId(): UUID = rootId("INCOME")

    private fun rootId(kind: String): UUID = jdbc
        .sql("SELECT id FROM t_categories WHERE workspace_id = :ws AND parent_id IS NULL AND kind = :kind")
        .param("ws", workspaceId)
        .param("kind", kind)
        .query(UUID::class.java)
        .single()

    private fun count() = jdbc.sql("SELECT count(*) FROM t_categories WHERE workspace_id = :ws")
        .param("ws", workspaceId)
        .query(Int::class.java).single()

    private fun idOf(json: String): UUID = UUID.fromString(Regex("\"id\"\\s*:\\s*\"([^\"]+)\"").find(json)!!.groupValues[1])

    private companion object {
        val USER = TestWorkspaces.TEST_SUBJECT
    }
}

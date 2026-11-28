package com.github.melancholic.fintrace.core.dao

import com.github.melancholic.fintrace.core.TestWorkspaces
import com.github.melancholic.fintrace.core.TestcontainersConfiguration
import com.github.melancholic.fintrace.core.dao.projection.AccountProjectionDAO
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.simple.JdbcClient
import java.util.*
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@Import(TestcontainersConfiguration::class)
@SpringBootTest
class UsedCurrenciesIntegrationTest(
    @Autowired private val statisticDAO: StatisticDAO,
    @Autowired private val jdbc: JdbcClient,
    @Autowired private val workspaceDAO: WorkspaceDAO,
    @Autowired private val usersDAO: UsersDAO,
    @Autowired private val accountDAO: AccountProjectionDAO,
) {

    @BeforeEach
    fun clean() = TestWorkspaces.reset(jdbc)

    @Test
    fun `no workspace uses no currency`() {
        assertTrue(statisticDAO.getUsedCurrencies().isEmpty())
    }

    @Test
    fun `accounts' currencies and workspace defaults, each once`() {
        val first = TestWorkspaces.create(workspaceDAO, usersDAO, name = "first", currency = "EUR")
        val second = TestWorkspaces.create(workspaceDAO, usersDAO, name = "second", currency = "AMD")
        TestWorkspaces.seedAccount(accountDAO, first, name = "a", currency = "USD")
        TestWorkspaces.seedAccount(accountDAO, first, name = "b", currency = "EUR")
        TestWorkspaces.seedAccount(accountDAO, second, name = "c", currency = "USD")

        assertEquals(setOf("AMD", "EUR", "USD"), statisticDAO.getUsedCurrencies())
    }

    @Test
    fun `an archived account's currency is still used`() {
        val workspace = TestWorkspaces.create(workspaceDAO, usersDAO, currency = "EUR")
        val account = TestWorkspaces.seedAccount(accountDAO, workspace, currency = "RSD")
        jdbc.sql("UPDATE t_accounts SET archived = true WHERE id = :id").param("id", account).update()

        assertEquals(setOf("EUR", "RSD"), statisticDAO.getUsedCurrencies())
    }

    @Test
    fun `a deleted workspace's currencies are not used`() {
        TestWorkspaces.create(workspaceDAO, usersDAO, name = "kept", currency = "EUR")
        val deleted = TestWorkspaces.create(workspaceDAO, usersDAO, name = "deleted", currency = "GEL")
        TestWorkspaces.seedAccount(accountDAO, deleted, currency = "RUB")
        markDeleted(deleted)

        assertEquals(setOf("EUR"), statisticDAO.getUsedCurrencies())
    }

    @Test
    fun `the function answers sorted`() {
        val workspace = TestWorkspaces.create(workspaceDAO, usersDAO, currency = "USD")
        listOf("RSD", "AMD", "EUR").forEach { TestWorkspaces.seedAccount(accountDAO, workspace, name = it, currency = it) }

        val ordered = jdbc.sql("SELECT currency FROM fn_used_currencies()").query(String::class.java).list()

        assertEquals(listOf("AMD", "EUR", "RSD", "USD"), ordered)
    }

    private fun markDeleted(workspace: UUID) {
        jdbc.sql("UPDATE t_workspaces SET status = 'DELETED', deleted_at = now() WHERE id = :id")
            .param("id", workspace)
            .update()
    }
}

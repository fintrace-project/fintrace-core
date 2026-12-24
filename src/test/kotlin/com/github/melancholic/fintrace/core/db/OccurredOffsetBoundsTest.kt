package com.github.melancholic.fintrace.core.db

import com.github.melancholic.fintrace.core.TestWorkspaces
import com.github.melancholic.fintrace.core.TestcontainersConfiguration
import com.github.melancholic.fintrace.core.dao.UsersDAO
import com.github.melancholic.fintrace.core.dao.WorkspaceDAO
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.simple.JdbcClient
import java.util.*
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** V0025: an offset stays within ±18 h, the bound `fn_balance_series` searches its 36-hour window by. */
@Import(TestcontainersConfiguration::class)
@SpringBootTest
class OccurredOffsetBoundsTest(
    @Autowired private val jdbc: JdbcClient,
    @Autowired private val workspaceDAO: WorkspaceDAO,
    @Autowired private val usersDAO: UsersDAO,
) {

    private lateinit var workspaceId: UUID

    @BeforeEach
    fun seed() {
        TestWorkspaces.reset(jdbc)
        workspaceId = TestWorkspaces.create(workspaceDAO, usersDAO)
    }

    @Test
    fun `an operation and an anchor take any offset up to 18 hours either way`() {
        listOf(-MAX_OFFSET, 0, MAX_OFFSET).forEach {
            assertEquals(1, insertOperation(it))
            assertEquals(1, insertAnchor(it))
        }
    }

    @Test
    fun `an operation past 18 hours is refused`() {
        listOf(-MAX_OFFSET - 1, MAX_OFFSET + 1).forEach {
            val failure = assertFailsWith<DataIntegrityViolationException> { insertOperation(it) }
            assertContains(failure.message.orEmpty(), "chk_t_operations_occurred_offset")
        }
    }

    @Test
    fun `an anchor past 18 hours is refused`() {
        listOf(-MAX_OFFSET - 1, MAX_OFFSET + 1).forEach {
            val failure = assertFailsWith<DataIntegrityViolationException> { insertAnchor(it) }
            assertContains(failure.message.orEmpty(), "chk_t_balance_anchors_occurred_offset")
        }
    }

    // Raw SQL: java.time.ZoneOffset cannot express an offset past ±18 h, so no DAO can write one
    private fun insertOperation(offset: Int): Int = jdbc.sql(
        """
        INSERT INTO t_operations (id, workspace_id, amount, occurred_at, occurred_offset, recorded_at, kind,
                                  account_id, category_id)
        VALUES (:id, :workspaceId, 1, now(), :offset, now(), 'INCOME', :accountId, :categoryId)
        """,
    )
        .param("id", UUID.randomUUID())
        .param("workspaceId", workspaceId)
        .param("offset", offset)
        .param("accountId", UUID.randomUUID())
        .param("categoryId", UUID.randomUUID())
        .update()

    private fun insertAnchor(offset: Int): Int = jdbc.sql(
        """
        INSERT INTO t_balance_anchors (id, workspace_id, account_id, value, occurred_at, occurred_offset, recorded_at)
        VALUES (:id, :workspaceId, :accountId, 1, now(), :offset, now())
        """,
    )
        .param("id", UUID.randomUUID())
        .param("workspaceId", workspaceId)
        .param("accountId", UUID.randomUUID())
        .param("offset", offset)
        .update()

    private companion object {
        const val MAX_OFFSET = 18 * 3600
    }
}

package com.github.melancholic.fintrace.core.facade

import com.github.melancholic.fintrace.core.TestWorkspaces
import com.github.melancholic.fintrace.core.TestcontainersConfiguration
import com.github.melancholic.fintrace.core.dao.UsersDAO
import com.github.melancholic.fintrace.core.dao.WorkspaceDAO
import com.github.melancholic.fintrace.core.dao.projection.AccountProjectionDAO
import com.github.melancholic.fintrace.core.dao.projection.CategoryProjectionDAO
import com.github.melancholic.fintrace.core.domain.command.CancelOperationCommand
import com.github.melancholic.fintrace.core.domain.command.CreateOperationCommand
import com.github.melancholic.fintrace.core.domain.command.ReviseOperationCommand
import com.github.melancholic.fintrace.core.domain.entity.CategorySystemCode
import com.github.melancholic.fintrace.core.domain.entity.OperationKind
import com.github.melancholic.fintrace.core.domain.event.payload.EventPayload
import com.github.melancholic.fintrace.core.domain.event.payload.OperationCreatedV1
import com.github.melancholic.fintrace.core.domain.projection.OperationProjection
import com.github.melancholic.fintrace.core.service.WorkspaceService
import com.github.melancholic.fintrace.core.util.TimestampProvider
import com.github.melancholic.fintrace.core.util.getInstant
import com.github.melancholic.fintrace.core.util.getInstantOrNull
import com.github.melancholic.fintrace.core.util.getOffsetDateTime
import com.github.melancholic.fintrace.core.util.toSqlParam
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.test.context.support.WithMockUser
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.databind.ObjectMapper
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.*
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Exercises the whole write path through its real entry point against a real Postgres, because
 * most of what can break here is SQL, `jsonb` binding and the transaction boundary — none of
 * which a mocked test would reach.
 */
@Import(TestcontainersConfiguration::class, CommandFacadeIntegrationTest.FixedClock::class)
@SpringBootTest
@WithMockUser(username = TestWorkspaces.TEST_SUBJECT)
class CommandFacadeIntegrationTest(
    @Autowired private val facade: CommandFacade,
    @Autowired private val jdbc: JdbcClient,
    @Autowired private val mapper: ObjectMapper,
    @Autowired private val workspaceDAO: WorkspaceDAO,
    @Autowired private val usersDAO: UsersDAO,
    @Autowired private val accountDAO: AccountProjectionDAO,
    @Autowired private val categoryDAO: CategoryProjectionDAO,
    @Autowired private val workspaceService: WorkspaceService,
    @Autowired private val transactions: TransactionTemplate,
) {

    private lateinit var workspaceId: UUID
    private lateinit var accountId: UUID
    private lateinit var categoryId: UUID

    @TestConfiguration
    class FixedClock {
        @Bean
        @Primary
        fun fixedTimestampProvider() = object : TimestampProvider {
            override fun now(): Instant = RECORDED_AT
            override fun today(zone: ZoneId): LocalDate = LocalDate.ofInstant(RECORDED_AT, zone)
        }
    }

    @BeforeEach
    fun clean() {
        TestWorkspaces.reset(jdbc)
        workspaceId = TestWorkspaces.create(workspaceDAO, usersDAO)
        accountId = TestWorkspaces.seedAccount(accountDAO, workspaceId)
        categoryId = TestWorkspaces.seedCategory(categoryDAO, workspaceId)
    }

    @Test
    fun `writes exactly one event and one projection row`() {
        facade.processCommand(command())

        assertEquals(1, count("t_events"))
        assertEquals(1, count("t_operations"))
    }

    @Test
    fun `returns the state it wrote, shared by the event and the projection`() {
        val returned = facade.processCommand(command())

        // The command answers with the row it applied, so the response cannot disagree with what
        // was written (§10.0).
        assertEquals(returned.id, event().entityId, "events.aggregate_id")
        assertEquals(returned.id, operation().id, "operations.id")
        assertEquals(returned.id, payload().id, "payload id")
        assertEquals(
            returned,
            operation().let {
                OperationProjection(
                    id = it.id,
                    workspaceId = it.workspaceId,
                    amount = it.amount,
                    kind = it.kind,
                    accountId = it.accountId,
                    categoryId = it.categoryId!!,
                    transferId = it.transferId,
                    counterpartId = it.counterpartId,
                    comment = it.comment,
                    externalRef = it.externalRef,
                    occurredAt = it.occurredAt,
                    recordedAt = it.recordedAt,
                )
            },
            "the returned row equals the stored one"
        )
    }

    @Test
    fun `classifies the event`() {
        facade.processCommand(command())

        val event = event()
        assertEquals("OPERATION", event.entityType)
        assertEquals("CREATED", event.eventType)
    }

    @Test
    fun `stores the payload as readable jsonb`() {
        facade.processCommand(command())

        val json = mapper.readTree(event().payload)
        assertEquals(OperationCreatedV1.TYPE, json.get("type").asString())
        assertEquals(OperationCreatedV1.VERSION, json.get("version").asInt())

        // Deserialised as EventPayload — the way a rebuild will read it back, knowing only
        // that the column holds some payload.
        assertTrue(payload() is OperationCreatedV1)
    }

    @Test
    fun `keeps occurred_at from the command and recorded_at from the clock`() {
        facade.processCommand(command())

        val event = event()
        assertEquals(OCCURRED_AT.toInstant(), event.occurredAt)
        assertEquals(RECORDED_AT, event.recordedAt)

        // §6.2: occurred_at is user-supplied and freely back-dated; recorded_at is when it
        // entered the system. They are independent, and here deliberately different.
        assertEquals(OCCURRED_AT, operation().occurredAt)
        assertEquals(RECORDED_AT, operation().recordedAt)
    }

    @Test
    fun `stores the business time as an instant beside the offset it was entered at`() {
        facade.processCommand(command())

        val (instant, offset) = jdbc.sql("SELECT occurred_at, occurred_offset FROM t_operations")
            .query { rs, _ -> rs.getInstant("occurred_at") to rs.getInt("occurred_offset") }
            .single()
        assertEquals(Instant.parse("2026-03-15T05:30:00Z"), instant)
        assertEquals(9 * 3600, offset)
    }

    @Test
    fun `agrees on recorded_at across envelope, payload and projection`() {
        facade.processCommand(command())

        // One clock read per command: a second call would put microseconds between these.
        assertEquals(RECORDED_AT, event().recordedAt)
        assertEquals(RECORDED_AT, payload().recordedAt)
        assertEquals(RECORDED_AT, operation().recordedAt)
    }

    @Test
    fun `preserves the amount exactly, sign and scale included`() {
        // The command carries the magnitude and the kind; the sign is applied on the way to the
        // event, so an EXPENSE is stored negative (§4.13).
        facade.processCommand(command(amount = BigDecimal("1234.5600")))

        val stored = operation().amount
        assertEquals(BigDecimal("-1234.5600"), stored)
        assertEquals(4, stored.scale())
        assertTrue(stored.signum() < 0, "expenses stay negative (§4.13)")
    }

    @Test
    fun `back-dating is accepted`() {
        val backDated = OffsetDateTime.parse("2020-01-01T08:00:00-05:00")

        facade.processCommand(command(occurredAt = backDated))

        // §6.1: retrospective entry is the norm, not an error path.
        assertEquals(backDated, operation().occurredAt)
        assertTrue(operation().recordedAt > operation().occurredAt.toInstant())
    }

    @Test
    fun `each command gets its own entity id and event sequence`() {
        val first = facade.processCommand(command()).id
        val second = facade.processCommand(command()).id

        assertTrue(first != second, "entity ids must be distinct")
        assertEquals(2, count("t_events"))
        assertEquals(2, count("t_operations"))

        val ids = jdbc.sql("SELECT id FROM t_events ORDER BY id")
            .query(Long::class.java).list().filterNotNull()
        assertEquals(ids.sorted(), ids, "events.id is the global order a rebuild replays by")
    }

    @Test
    fun `isolates workspaces`() {
        val other = TestWorkspaces.create(workspaceDAO, usersDAO, name = "other-workspace")
        // Its own account and category: an operation may only reference entities in its own
        // workspace, so reusing this workspace's would be rejected — which is the point.
        val otherAccount = TestWorkspaces.seedAccount(accountDAO, other)
        val otherCategory = TestWorkspaces.seedCategory(categoryDAO, other)

        facade.processCommand(command())
        facade.processCommand(
            command(workspaceId = other, accountId = otherAccount, categoryId = otherCategory)
        )

        assertEquals(1, countIn(workspaceId))
        assertEquals(1, countIn(other))
    }

    @Test
    fun `files an operation with no category under its branch's Others`() {
        // Needs the seeded system categories, so this one workspace goes through the service.
        val seeded = TestWorkspaces.createWithCategories(transactions, workspaceService, usersDAO, name = "seeded")
        val account = TestWorkspaces.seedAccount(accountDAO, seeded)

        val expense = facade.processCommand(
            command(workspaceId = seeded, accountId = account, categoryId = null)
        )

        // Resolved at command time, not at projection time: the event has to name the category it
        // chose, or a rebuild and the log disagree about what happened (§5.1).
        assertEquals(
            systemCategory(seeded, CategorySystemCode.EXPENSE_OTHERS),
            expense.categoryId,
            "an uncategorised expense lands in the expense branch's Others",
        )
        assertEquals(expense.categoryId, payloadOf(expense.id).categoryId, "the event carries the resolved id")
    }

    @Test
    fun `resolves Others per branch, not once for the workspace`() {
        val seeded = TestWorkspaces.createWithCategories(transactions, workspaceService, usersDAO, name = "seeded")
        val account = TestWorkspaces.seedAccount(accountDAO, seeded)

        val income = facade.processCommand(
            CreateOperationCommand(
                workspaceId = seeded,
                occurredAt = OCCURRED_AT,
                amount = BigDecimal("100.0000"),
                accountId = account,
                kind = OperationKind.INCOME,
                categoryId = null,
                comment = null,
            )
        )

        assertEquals(systemCategory(seeded, CategorySystemCode.INCOME_OTHERS), income.categoryId)
        assertEquals(BigDecimal("100.0000"), income.amount, "an income is stored positive")
    }

    @Test
    fun `revises an operation in place`() {
        val id = facade.processCommand(command()).id

        facade.processCommand(revise(id, amount = BigDecimal("250.0000")))

        // A revision is a second event over the same aggregate, not a second operation: the
        // projection holds current state only (§4.3).
        assertEquals(2, count("t_events"))
        assertEquals(1, count("t_operations"))
        assertEquals(id, operation().id)
        assertEquals(BigDecimal("-250.0000"), operation().amount, "an EXPENSE is stored signed")
    }

    @Test
    fun `classifies a revision and keeps the aggregate id`() {
        val id = facade.processCommand(command()).id

        facade.processCommand(revise(id))

        val revision = events().last()
        assertEquals("REVISED", revision.eventType)
        assertEquals("OPERATION", revision.entityType)
        assertEquals(id, revision.entityId, "the revision belongs to the operation it revises")
    }

    @Test
    fun `a revision can move the business date`() {
        val id = facade.processCommand(command()).id
        val moved = OffsetDateTime.parse("2019-07-04T12:00:00-05:00")

        facade.processCommand(revise(id, occurredAt = moved))

        // Correcting occurred_at is an ordinary edit, and the projection follows the latest event.
        assertEquals(moved, operation().occurredAt)
    }

    @Test
    fun `cancelling removes the row and keeps the log`() {
        val id = facade.processCommand(command()).id

        facade.processCommand(cancel(id))

        // §10.2: a cancelled operation disappears entirely rather than being flagged, so no
        // query has to remember to filter it out.
        assertEquals(0, count("t_operations"))
        assertEquals(2, count("t_events"))
    }

    @Test
    fun `classifies a cancellation and keeps the aggregate id`() {
        val id = facade.processCommand(command()).id

        facade.processCommand(cancel(id))

        val cancellation = events().last()
        assertEquals("CANCELLED", cancellation.eventType)
        assertEquals(id, cancellation.entityId, "the cancellation names the operation it cancels")
    }

    @Test
    fun `cancelling one operation leaves the others alone`() {
        val doomed = facade.processCommand(command()).id
        val kept = facade.processCommand(command(amount = BigDecimal("7.0000"))).id

        facade.processCommand(cancel(doomed))

        assertEquals(1, count("t_operations"))
        assertEquals(kept, operation().id)
    }

    // ---------------------------------------------------------------- touched_at (4.15a)
    // This class runs on a fixed clock, so every touch carries RECORDED_AT; "untouched" is checked against NULL

    @Test
    fun `an operation touches its account and its category, and no other`() {
        val other = TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "other")

        facade.processCommand(command())

        assertEquals(RECORDED_AT, TestWorkspaces.touchedAt(jdbc, "t_accounts", accountId))
        assertEquals(RECORDED_AT, TestWorkspaces.touchedAt(jdbc, "t_categories", categoryId))
        assertEquals(null, TestWorkspaces.touchedAt(jdbc, "t_accounts", other))
    }

    @Test
    fun `revising an operation onto another account touches the new one only`() {
        val other = TestWorkspaces.seedAccount(accountDAO, workspaceId, name = "other")
        val id = facade.processCommand(command()).id
        untouch(accountId)

        facade.processCommand(revise(id).copy(accountId = other))

        assertEquals(RECORDED_AT, TestWorkspaces.touchedAt(jdbc, "t_accounts", other))
        assertEquals(null, TestWorkspaces.touchedAt(jdbc, "t_accounts", accountId), "the account it left is not touched")
    }

    @Test
    fun `cancelling an operation touches nothing`() {
        val id = facade.processCommand(command()).id
        untouch(accountId)
        jdbc.sql("UPDATE t_categories SET touched_at = NULL WHERE id = :id").param("id", categoryId).update()

        facade.processCommand(cancel(id))

        assertEquals(null, TestWorkspaces.touchedAt(jdbc, "t_accounts", accountId))
        assertEquals(null, TestWorkspaces.touchedAt(jdbc, "t_categories", categoryId))
    }

    @Test
    fun `a command touches its workspace and leaves the workspace's version and updated_at alone`() {
        // ACTIVE first, or activation bumps the version and updated_at itself
        jdbc.sql("UPDATE t_workspaces SET status = 'ACTIVE', touched_at = :old WHERE id = :id")
            .param("old", RECORDED_AT.minus(1, ChronoUnit.DAYS).toSqlParam()).param("id", workspaceId).update()
        val before = workspaceRow()

        facade.processCommand(command())

        val after = workspaceRow()
        assertEquals(RECORDED_AT, after.touchedAt)
        assertEquals(before.version, after.version, "a held version must not go stale because an operation was added")
        assertEquals(before.updatedAt, after.updatedAt)
    }

    @Test
    fun `a rejected command leaves its workspace untouched`() {
        val old = RECORDED_AT.minus(1, ChronoUnit.DAYS)
        jdbc.sql(
            "UPDATE t_workspaces SET touched_at = :old WHERE id = :id"
        ).param("old", old.toSqlParam()).param("id", workspaceId).update()

        assertFails { facade.processCommand(command().copy(accountId = UUID.randomUUID())) }

        assertEquals(old, TestWorkspaces.touchedAt(jdbc, "t_workspaces", workspaceId))
    }

    private fun workspaceRow(): WorkspaceTouchRow = jdbc
        .sql("SELECT version, updated_at, touched_at FROM t_workspaces WHERE id = :id")
        .param("id", workspaceId)
        .query { rs, _ ->
            WorkspaceTouchRow(
                rs.getLong("version"),
                rs.getInstant("updated_at"),
                rs.getInstantOrNull("touched_at"),
            )
        }
        .single()

    private data class WorkspaceTouchRow(
        val version: Long,
        val updatedAt: Instant,
        val touchedAt: Instant?
    )

    private fun untouch(accountId: UUID) =
        jdbc.sql("UPDATE t_accounts SET touched_at = NULL WHERE id = :id").param("id", accountId).update()

    private fun command(
        workspaceId: UUID = this.workspaceId,
        occurredAt: OffsetDateTime = OCCURRED_AT,
        amount: BigDecimal = BigDecimal("100.0000"),
        accountId: UUID = this.accountId,
        categoryId: UUID? = this.categoryId,
    ) = CreateOperationCommand(
        workspaceId = workspaceId,
        occurredAt = occurredAt,
        amount = amount,
        accountId = accountId,
        kind = OperationKind.EXPENSE,
        categoryId = categoryId,
        comment = null,
    )

    private fun revise(
        operationId: UUID,
        workspaceId: UUID = this.workspaceId,
        occurredAt: OffsetDateTime = OCCURRED_AT,
        amount: BigDecimal = BigDecimal("200.0000"),
    ) = ReviseOperationCommand(
        workspaceId = workspaceId,
        operationId = operationId,
        occurredAt = occurredAt,
        amount = amount,
        accountId = accountId,
        kind = OperationKind.EXPENSE,
        categoryId = categoryId,
        comment = null,
    )

    private fun cancel(
        operationId: UUID,
        workspaceId: UUID = this.workspaceId,
        occurredAt: OffsetDateTime = OCCURRED_AT,
    ) = CancelOperationCommand(workspaceId = workspaceId, operationId = operationId)

    private fun count(table: String) = jdbc.sql("SELECT count(*) FROM $table").query(Int::class.java).single()

    private fun countIn(workspaceId: UUID) = jdbc
        .sql("SELECT count(*) FROM t_operations WHERE workspace_id = :id")
        .param("id", workspaceId)
        .query(Int::class.java).single()

    private fun event(): EventRow = events().single()

    private fun events(): List<EventRow> = jdbc
        .sql(
            """
			SELECT aggregate_type, aggregate_id, event_type, payload, occurred_at, recorded_at
			FROM t_events ORDER BY id
			"""
        )
        .query { rs, _ ->
            EventRow(
                entityType = rs.getString("aggregate_type"),
                entityId = rs.getObject("aggregate_id", UUID::class.java),
                eventType = rs.getString("event_type"),
                payload = rs.getString("payload"),
                occurredAt = rs.getInstant("occurred_at"),
                recordedAt = rs.getInstant("recorded_at"),
            )
        }
        .list()

    private fun operation(): OperationRow = jdbc
        .sql(
            """
			SELECT id, workspace_id, amount, kind, account_id, category_id, transfer_id,
			       counterpart_id, comment, external_ref, occurred_at, occurred_offset, recorded_at
			FROM t_operations ORDER BY occurred_at
			"""
        )
        .query { rs, _ ->
            OperationRow(
                id = rs.getObject("id", UUID::class.java),
                workspaceId = rs.getObject("workspace_id", UUID::class.java),
                amount = rs.getBigDecimal("amount"),
                kind = OperationKind.valueOf(rs.getString("kind")),
                accountId = rs.getObject("account_id", UUID::class.java),
                categoryId = rs.getObject("category_id", UUID::class.java),
                transferId = rs.getObject("transfer_id", UUID::class.java),
                counterpartId = rs.getObject("counterpart_id", UUID::class.java),
                comment = rs.getString("comment"),
                externalRef = rs.getString("external_ref"),
                occurredAt = rs.getOffsetDateTime("occurred_at", "occurred_offset"),
                recordedAt = rs.getInstant("recorded_at"),
            )
        }
        .single()

    private fun payload(): EventPayload = assertNotNull(mapper.readValue(events().first().payload, EventPayload::class.java))

    private fun systemCategory(workspaceId: UUID, code: CategorySystemCode): UUID = jdbc
        .sql("SELECT id FROM t_categories WHERE workspace_id = :ws AND system_code = :code")
        .param("ws", workspaceId).param("code", code.name)
        .query(UUID::class.java).single()

    private fun payloadOf(operationId: UUID): OperationCreatedV1 = jdbc
        .sql("SELECT payload FROM t_events WHERE aggregate_id = :id ORDER BY id DESC LIMIT 1")
        .param("id", operationId)
        .query(String::class.java).single()
        .let { mapper.readValue(it, EventPayload::class.java) as OperationCreatedV1 }

    private data class EventRow(
        val entityType: String,
        val entityId: UUID,
        val eventType: String,
        val payload: String,
        val occurredAt: Instant,
        val recordedAt: Instant,
    )

    private data class OperationRow(
        val id: UUID,
        val workspaceId: UUID,
        val amount: BigDecimal,
        val kind: OperationKind,
        val accountId: UUID,
        val categoryId: UUID?,
        val transferId: UUID?,
        val counterpartId: UUID?,
        val comment: String?,
        val externalRef: String?,
        val occurredAt: OffsetDateTime,
        val recordedAt: Instant,
    )

    private companion object {
        val OCCURRED_AT: OffsetDateTime = OffsetDateTime.parse("2026-03-15T14:30:00+09:00")
        val RECORDED_AT: Instant = Instant.parse("2026-03-16T09:00:00Z")
    }
}

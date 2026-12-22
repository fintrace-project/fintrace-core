package com.github.melancholic.fintrace.core.facade

import com.github.melancholic.fintrace.core.TestWorkspaces
import com.github.melancholic.fintrace.core.TestcontainersConfiguration
import com.github.melancholic.fintrace.core.api.v1.dto.*
import com.github.melancholic.fintrace.core.config.WorkspaceImportConstants.IMPORT_LEASE_TIME
import com.github.melancholic.fintrace.core.dao.ImportJobDAO
import com.github.melancholic.fintrace.core.dao.UsersDAO
import com.github.melancholic.fintrace.core.dao.projection.AccountProjectionDAO
import com.github.melancholic.fintrace.core.domain.command.CreateAccountCommand
import com.github.melancholic.fintrace.core.domain.command.CreateOperationCommand
import com.github.melancholic.fintrace.core.domain.entity.CategoryKind
import com.github.melancholic.fintrace.core.domain.entity.ImportJobStatistics
import com.github.melancholic.fintrace.core.domain.entity.ImportJobStatus
import com.github.melancholic.fintrace.core.domain.entity.ImportProblemCode
import com.github.melancholic.fintrace.core.domain.entity.ImporterDetails
import com.github.melancholic.fintrace.core.domain.entity.OperationKind
import com.github.melancholic.fintrace.core.domain.entity.WorkspaceStatus
import com.github.melancholic.fintrace.core.domain.event.EntityType
import com.github.melancholic.fintrace.core.exception.ActionConflictException
import com.github.melancholic.fintrace.core.exception.OperationNotAllowedException
import com.github.melancholic.fintrace.core.service.ImportLifecycleService
import com.github.melancholic.fintrace.core.service.WorkspaceService
import com.github.melancholic.fintrace.core.util.getInstantOrNull
import com.github.melancholic.fintrace.core.util.getOffsetDateTime
import com.github.melancholic.fintrace.core.util.toSqlParam
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.test.context.support.WithMockUser
import org.springframework.transaction.support.TransactionTemplate
import java.math.BigDecimal
import java.time.Instant
import java.time.OffsetDateTime
import java.util.*
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The import endpoint (2.18–2.22), asserted through the facade so the three transactions of
 * decision 10 are real ones.
 *
 * The ids come from the payload rather than from Core (§5.1, reversed at M2), so every assertion
 * here can name the row it expects instead of searching for it.
 */
@Import(TestcontainersConfiguration::class)
@SpringBootTest
@WithMockUser(username = TestWorkspaces.TEST_SUBJECT)
class ImportFacadeIntegrationTest(
    @Autowired private val importFacade: ImportFacade,
    @Autowired private val commandFacade: CommandFacade,
    @Autowired private val adminFacade: AdminFacade,
    @Autowired private val workspaceFacade: WorkspaceFacade,
    @Autowired private val jdbc: JdbcClient,
    @Autowired private val workspaceService: WorkspaceService,
    @Autowired private val importLifecycleService: ImportLifecycleService,
    @Autowired private val usersDAO: UsersDAO,
    @Autowired private val accountDAO: AccountProjectionDAO,
    @Autowired private val importJobDAO: ImportJobDAO,
    @Autowired private val transactions: TransactionTemplate,
) {

    private lateinit var workspaceId: UUID

    @BeforeEach
    fun seed() {
        TestWorkspaces.reset(jdbc)
        workspaceId = TestWorkspaces.createWithCategories(transactions, workspaceService, usersDAO)
    }

    // ---------------------------------------------------------------- happy path

    @Test
    fun `imports every section and activates the workspace`() {
        val job = importFacade.importWorkspaceData(workspaceId, fullPayload())

        assertEquals(ImportJobStatus.SUCCEEDED, job.status)
        assertEquals(2, job.accounts)
        assertEquals(1, job.categories)
        assertEquals(1, job.operations)
        assertEquals(1, job.transfers)
        assertEquals(1, job.anchors)
        assertNotNull(job.finishedAt)

        assertEquals("ACTIVE", status(), "a successful import closes import for this workspace")
        assertEquals(2, count("t_accounts"))
        assertEquals(3, count("t_operations"), "one operation plus the transfer's two legs")
        // The four seeded system categories plus the imported one
        assertEquals(5, count("t_categories"))
    }

    @Test
    fun `records the job with the importer that produced it`() {
        val job = importFacade.importWorkspaceData(workspaceId, fullPayload())

        assertEquals(IMPORTER_NAME, job.importerName)
        assertEquals(IMPORTER_VERSION, job.importerVersion)
        assertEquals(workspaceId, job.workspaceId)
    }

    // ---------------------------------------------------------------- identity

    @Test
    fun `uses the ids the importer supplied, and keeps the source reference`() {
        importFacade.importWorkspaceData(workspaceId, fullPayload())

        val row = jdbc.sql("SELECT external_ref FROM t_accounts WHERE id = :id AND workspace_id = :ws")
            .param("id", CASH).param("ws", workspaceId)
            .query(String::class.java).single()

        assertEquals("mok-account:1", row, "the payload's id is the row's id, and the ref survives")
    }

    // ---------------------------------------------------------------- the import marker

    @Test
    fun `every imported event names its import job, nested anchors included`() {
        // §4.13: a rebuild has no CommandContext, so only the marker tells it an event came from an import
        val job = importFacade.importWorkspaceData(workspaceId, fullPayload())
        val seeded = seededCategoryIds()

        val imported = eventMarkers().filter { it.aggregateId !in seeded }

        assertEquals(2, imported.count { it.aggregateType == "BALANCE_ANCHOR" }, "the opening anchor and the closing one")
        assertEquals(setOf<UUID?>(job.id), imported.map { it.importJobId }.toSet())
    }

    @Test
    fun `an import's events are all recorded at the moment its job started`() {
        val job = importFacade.importWorkspaceData(workspaceId, fullPayload())
        val startedAt = jobStartedAt(job.id)

        val recordedAt = jdbc.sql("SELECT DISTINCT recorded_at FROM t_events WHERE import_job_id = :id")
            .param("id", job.id)
            .query(OffsetDateTime::class.java)
            .list()
            .map { it!!.toInstant() }

        assertEquals(listOf(startedAt), recordedAt, "one import, one moment")
    }

    @Test
    fun `an import touches no account or category`() {
        importFacade.importWorkspaceData(workspaceId, fullPayload())

        assertEquals(emptySet(), touched("t_accounts"))
        assertEquals(seededCategoryIds(), touched("t_categories"), "only the seed's own touches remain")
    }

    @Test
    fun `a successful import touches its workspace at the moment its job started`() {
        val job = importFacade.importWorkspaceData(workspaceId, fullPayload())

        assertEquals(jobStartedAt(job.id), TestWorkspaces.touchedAt(jdbc, "t_workspaces", workspaceId), "the same moment as its events")
    }

    @Test
    fun `a failed import leaves the workspace's touched_at as it was`() {
        val before = TestWorkspaces.touchedAt(jdbc, "t_workspaces", workspaceId)

        importFacade.importWorkspaceData(workspaceId, payloadFailingAtDispatch())

        assertEquals("NEW", status(), "sanity: the import failed")
        assertEquals(before, TestWorkspaces.touchedAt(jdbc, "t_workspaces", workspaceId))
    }

    @Test
    fun `the first write after an import touches what it names, and nothing else it imported`() {
        importFacade.importWorkspaceData(workspaceId, fullPayload())

        commandFacade.processCommand(
            CreateOperationCommand(
                workspaceId = workspaceId,
                occurredAt = OCCURRED_AT.plusDays(2),
                amount = BigDecimal("5.0000"),
                accountId = CARD,
                kind = OperationKind.EXPENSE,
                categoryId = FOOD,
                comment = null,
            )
        )

        assertEquals(setOf(CARD), touched("t_accounts"))
        assertEquals(seededCategoryIds() + FOOD, touched("t_categories"))
    }

    @Test
    fun `replaying an imported workspace leaves what it imported untouched`() {
        importFacade.importWorkspaceData(workspaceId, fullPayload())

        adminFacade.replayWorkspace(workspaceId)

        // A rebuild has no CommandContext; only each event's import marker keeps it from touching
        assertEquals(emptySet(), touched("t_accounts"))
        assertEquals(seededCategoryIds(), touched("t_categories"))
    }

    private fun jobStartedAt(jobId: UUID): Instant = jdbc.sql("SELECT started_at FROM t_import_jobs WHERE id = :id").param("id", jobId)
        .query(OffsetDateTime::class.java).single().toInstant()

    private fun touched(table: String): Set<UUID> = jdbc.sql("SELECT id FROM $table WHERE workspace_id = :ws AND touched_at IS NOT NULL")
        .param("ws", workspaceId).query(UUID::class.java).list().filterNotNull().toSet()

    @Test
    fun `a command's events name no import job`() {
        commandFacade.processCommand(
            CreateAccountCommand(
                workspaceId = workspaceId,
                name = "manual",
                currency = "EUR",
                icon = null,
                initialBalance = BigDecimal("10.0000"),
                initialBalanceAt = OffsetDateTime.now(),
            )
        )

        val markers = eventMarkers()

        assertEquals(2, markers.count { it.aggregateType in setOf("ACCOUNT", "BALANCE_ANCHOR") })
        assertEquals(setOf<UUID?>(null), markers.map { it.importJobId }.toSet(), "the seed's events and the command's alike")
    }

    // ---------------------------------------------------------------- the balance trap

    @Test
    fun `dates the opening anchor from the payload, not from the clock`() {
        // An anchor dated `now` sits after every imported operation and suppresses them from the
        // balance entirely (§4.6, decision 5) — silently, with plausible figures.
        importFacade.importWorkspaceData(workspaceId, fullPayload())

        val occurredAt = jdbc.sql(
            "SELECT occurred_at, occurred_offset FROM t_balance_anchors WHERE account_id = :id AND workspace_id = :ws " +
                "ORDER BY occurred_at LIMIT 1"
        ).param("id", CASH).param("ws", workspaceId)
            .query { rs, _ -> rs.getOffsetDateTime("occurred_at", "occurred_offset") }.single()

        assertEquals(OPENED_AT, occurredAt)
        assertTrue(occurredAt.isBefore(OCCURRED_AT), "the opening anchor must precede the operations it explains")
    }

    // ---------------------------------------------------------------- archiving

    @Test
    fun `archives an account only after its anchors have landed`() {
        // Decision 7: an anchor on an archived account is refused, so archiving must come last —
        // an archived account carrying an anchor is exactly the case that breaks a naive order.
        val job = importFacade.importWorkspaceData(workspaceId, payloadWithArchivedAccount())

        assertEquals(ImportJobStatus.SUCCEEDED, job.status)
        assertTrue(accountDAO.getById(workspaceId, CARD).archived, "the account ends archived")
        assertEquals(
            2,
            count("t_balance_anchors WHERE account_id = '$CARD'"),
            "both its opening balance and its own anchor were written before it was archived",
        )
    }

    // ---------------------------------------------------------------- failure

    @Test
    fun `a failed import leaves a genuinely empty NEW workspace and a FAILED job`() {
        // §4.2 and 2.22: the repair for a failed import is to retry it, which only works if
        // nothing survives. The job row must survive anyway — that is decision 10's whole point.
        importFacade.importWorkspaceData(workspaceId, payloadFailingAtDispatch())

        assertEquals("NEW", status(), "the workspace must still be importable")
        assertEquals(0, count("t_accounts"))
        assertEquals(0, count("t_operations"))
        assertEquals(0, count("t_balance_anchors"))

        val job = jobRow()
        assertEquals("FAILED", job.first)
        assertNotNull(job.second, "a failed import records when it finished")
    }

    @Test
    fun `the events of a failed import are rolled back`() {
        val before = count("t_events")

        importFacade.importWorkspaceData(workspaceId, payloadFailingAtDispatch())

        assertEquals(before, count("t_events"), "an import that fails appends nothing to the log")
    }

    @Test
    fun `a payload the command path refuses answers with the job, naming what was refused`() {
        // An INCOME operation filed under an expense category: the pre-pass leaves that to the
        // command, and the importer must still learn which record it was.
        val job = importFacade.importWorkspaceData(workspaceId, payloadFailingAtDispatch())

        assertEquals(ImportJobStatus.FAILED, job.status)
        val problem = job.problems.single()
        assertEquals(ImportProblemCode.REFUSED_BY_COMMAND, problem.code)
        assertEquals(EntityType.OPERATION, problem.aggregateType)
        assertEquals(setOf(LUNCH), problem.affectedIDs)
    }

    @Test
    fun `refuses an imported account whose icon is outside the set`() {
        val payload = envelope(
            ImportPayloadRequest(
                accounts = listOf(
                    ImportAccountRequest(
                        id = CASH,
                        externalRef = null,
                        name = "cash",
                        currency = "EUR",
                        icon = "no-such-icon",
                        initialBalance = null,
                        initialBalanceAt = null,
                    ),
                ),
            )
        )

        val job = importFacade.importWorkspaceData(workspaceId, payload)

        assertEquals(ImportJobStatus.FAILED, job.status)
        val problem = job.problems.single()
        assertEquals(EntityType.ACCOUNT, problem.aggregateType)
        assertEquals(setOf(CASH), problem.affectedIDs)
    }

    @Test
    fun `refuses an imported category whose icon is outside the set`() {
        val payload = envelope(
            ImportPayloadRequest(categories = listOf(category(FOOD, parentId = null).copy(icon = "no-such-icon")))
        )

        val job = importFacade.importWorkspaceData(workspaceId, payload)

        assertEquals(ImportJobStatus.FAILED, job.status)
        val problem = job.problems.single()
        assertEquals(EntityType.CATEGORY, problem.aggregateType)
        assertEquals(setOf(FOOD), problem.affectedIDs)
    }

    // ---------------------------------------------------------------- guards

    @Test
    fun `refuses a workspace that is no longer NEW`() {
        commandFacade.processCommand(
            CreateAccountCommand(workspaceId = workspaceId, name = "manual", currency = "EUR", icon = null)
        )

        assertThrows<OperationNotAllowedException> {
            importFacade.importWorkspaceData(workspaceId, fullPayload())
        }
    }

    @Test
    fun `refuses a NEW workspace that already holds data`() {
        // Status alone is not enough: rows can reach a NEW workspace without activating it.
        TestWorkspaces.seedAccount(accountDAO, workspaceId)

        assertThrows<OperationNotAllowedException> {
            importFacade.importWorkspaceData(workspaceId, fullPayload())
        }
    }

    @Test
    fun `refuses a second import once the first has activated the workspace`() {
        importFacade.importWorkspaceData(workspaceId, fullPayload())

        assertThrows<OperationNotAllowedException> {
            importFacade.importWorkspaceData(workspaceId, fullPayload())
        }
        assertFalse(count("t_accounts") > 2, "the refused import wrote nothing")
    }

    // ---------------------------------------------------------------- concurrent access

    /**
     * These drive the guard rather than two real threads. The mutex is a single-statement
     * compare-and-swap (`changeStatus` from `NEW`), so a second caller arriving mid-import sees
     * exactly what a sequential second call sees — `IMPORTING` — and threads would only add
     * flakiness to the same assertion.
     */

    @Test
    fun `refuses a manual command while an import is in flight`() {
        beginImport()

        // The whole reason §4.1.1 gained the status: a command landing mid-import made §4.2's
        // no-overlap property false, and left a workspace a failed import could not retry into.
        assertThrows<OperationNotAllowedException> {
            commandFacade.processCommand(
                CreateAccountCommand(workspaceId = workspaceId, name = "manual", currency = "EUR", icon = null)
            )
        }
        assertEquals(0, count("t_accounts"), "the refused command wrote nothing")
    }

    @Test
    fun `refuses a second import while the first is in flight`() {
        beginImport()

        assertThrows<OperationNotAllowedException> { importFacade.importWorkspaceData(workspaceId, fullPayload()) }
        assertEquals("IMPORTING", status(), "the running import keeps the workspace")
    }

    @Test
    fun `only one of two callers takes the workspace`() {
        beginImport()

        // The second caller's compare-and-swap finds no row in NEW and must refuse rather than
        // join the import already under way.
        assertThrows<OperationNotAllowedException> { beginImport() }
    }

    @Test
    fun `still serves reads while an import is in flight`() {
        beginImport()

        // IMPORTING is readable on purpose — §7.6's progress polling has to see the workspace.
        assertEquals(WorkspaceStatus.IMPORTING, workspaceFacade.getWorkspace(workspaceId).status)
    }

    @Test
    fun `still allows deleting a workspace left in flight`() {
        beginImport()

        // TO_DELETE includes IMPORTING so a stranded workspace is never a dead end, whatever
        // happens to the lease.
        workspaceFacade.deleteWorkspace(workspaceId, version())

        assertEquals("DELETED", status())
    }

    @Test
    fun `a failed import hands the workspace back`() {
        importFacade.importWorkspaceData(workspaceId, payloadFailingAtDispatch())

        // The repair is what makes the retry in §4.2 real; without it the workspace stays
        // IMPORTING and only the lease could release it.
        assertEquals("NEW", status())
        assertEquals(null, importStartedAt(), "the lease is released with the status")

        // And the retry actually works.
        val job = importFacade.importWorkspaceData(workspaceId, fullPayload())
        assertEquals(ImportJobStatus.SUCCEEDED, job.status)
    }

    // ---------------------------------------------------------------- the pre-pass

    @Test
    fun `refuses a payload whose ids are not version 7, and imports nothing`() {
        val job = importFacade.importWorkspaceData(workspaceId, payloadWithV4Ids())

        assertEquals(ImportJobStatus.FAILED, job.status)
        assertEquals(0, count("t_accounts"), "a rejected payload reaches no projection")
        // Four, not zero: the system categories the workspace was seeded with (§4.7).
        assertEquals(4, count("t_categories"), "nothing from the payload was created")
        assertEquals("NEW", status(), "the workspace is handed back for a corrected retry")
    }

    @Test
    fun `records what was wrong with the payload on the job row`() {
        val job = importFacade.importWorkspaceData(workspaceId, payloadWithV4Ids())

        val problem = job.problems.single()
        assertEquals(ImportProblemCode.WRONG_UUID_VERSION, problem.code)
        assertEquals(setOf(BAD_CATEGORY), problem.affectedIDs)
        assertNotNull(job.message, "the job says it was a validation failure")
    }

    /**
     * The problems survive a round trip through `import_problems`, not just the in-memory return —
     * which is the only thing that makes them retrievable after the 400 has been answered.
     */
    @Test
    fun `reads the recorded problems back from the job row`() {
        val job = importFacade.importWorkspaceData(workspaceId, payloadWithV4Ids())

        val reread = jdbc.sql("SELECT import_problems FROM t_import_jobs WHERE id = :id")
            .param("id", job.id)
            .query(String::class.java)
            .single()

        assertTrue(reread.contains(BAD_CATEGORY.toString()), "the stored jsonb names the offending id: was '$reread'")
    }

    /** `field` and `affectedCount` survive `import_problems`, not just the in-memory return. */
    @Test
    fun `reads a problem's field and count back from the job row`() {
        val job = importFacade.importWorkspaceData(workspaceId, payloadWithDanglingParent())

        val problem = importJobDAO.getById(workspaceId, job.id).problems.single()

        assertEquals("parentId", problem.field)
        assertEquals(1, problem.affectedCount)
    }

    /** A row written before `field` and `affectedCount` existed must still deserialise — the pre-code rows lesson. */
    @Test
    fun `reads back a problem recorded before field and count existed`() {
        val job = importFacade.importWorkspaceData(workspaceId, payloadWithV4Ids())
        jdbc.sql("UPDATE t_import_jobs SET import_problems = CAST(:problems AS jsonb) WHERE id = :id")
            .param("id", job.id)
            .param(
                "problems",
                """[{"code":"WRONG_UUID_VERSION","message":"m","aggregateType":"CATEGORY","affectedIDs":["$BAD_CATEGORY"]}]"""
            )
            .update()

        val problem = importJobDAO.getById(workspaceId, job.id).problems.single()

        assertEquals(null, problem.field)
        assertEquals(1, problem.affectedCount, "the count defaults to the ids listed")
    }

    /** B5: the categories section is flat, so ordering it is Core's job, not the importer's. */
    @Test
    fun `imports categories listed child before parent`() {
        val job = importFacade.importWorkspaceData(workspaceId, payloadWithChildBeforeParent())

        assertEquals(ImportJobStatus.SUCCEEDED, job.status)
        assertEquals(6, count("t_categories"), "the four seeded categories plus both imported ones")
        assertEquals(FOOD, parentOf(CAFE))
        assertEquals(systemCategoryId("EXPENSE_ROOT"), parentOf(FOOD))
    }

    /** B5: the cyclic commands are never dispatched, so only the pre-pass can see the defect. */
    @Test
    fun `refuses a parent cycle in the pre-pass, and dispatches nothing`() {
        val events = count("t_events")

        val job = importFacade.importWorkspaceData(workspaceId, payloadWithParentCycle())

        assertEquals(ImportJobStatus.FAILED, job.status)
        assertEquals(ImportProblemCode.CYCLIC_REFERENCES, job.problems.single().code)
        assertEquals(setOf(FOOD, CAFE), job.problems.single().affectedIDs)
        assertEquals(events, count("t_events"), "nothing was dispatched")
        assertEquals("NEW", status())
    }

    @Test
    fun `refuses a dangling parent in the pre-pass, naming the missing id`() {
        val job = importFacade.importWorkspaceData(workspaceId, payloadWithDanglingParent())

        assertEquals(ImportJobStatus.FAILED, job.status)
        val problem = job.problems.single()
        assertEquals(ImportProblemCode.UNRESOLVED_REFERENCE, problem.code)
        assertEquals(setOf(NOWHERE), problem.affectedIDs)
        assertEquals(4, count("t_categories"))
    }

    /** Step 1's "done when": a dangling account leaves the workspace NEW, nothing dispatched, a FAILED job. */
    @Test
    fun `refuses a dangling account in the pre-pass, and dispatches nothing`() {
        val events = count("t_events")

        val job = importFacade.importWorkspaceData(workspaceId, payloadWithDanglingAccount())

        assertEquals(ImportJobStatus.FAILED, job.status)
        val problem = job.problems.single()
        assertEquals(ImportProblemCode.UNRESOLVED_REFERENCE, problem.code)
        assertEquals(setOf(NOWHERE), problem.affectedIDs)
        assertEquals(events, count("t_events"), "nothing was dispatched")
        assertEquals(0, count("t_accounts"))
        assertEquals("NEW", status())
    }

    @Test
    fun `a corrected payload imports after a rejection`() {
        assertEquals(ImportJobStatus.FAILED, importFacade.importWorkspaceData(workspaceId, payloadWithV4Ids()).status)

        val job = importFacade.importWorkspaceData(workspaceId, fullPayload())

        assertEquals(ImportJobStatus.SUCCEEDED, job.status)
        assertEquals("ACTIVE", status())
    }

    // ---------------------------------------------------------------- abandoned imports

    @Test
    fun `releases a workspace whose import lease expired`() {
        val jobId = beginImport()
        expireLease()

        val workspace = transactions.execute { workspaceService.requireWritable(ownerId(), workspaceId) }!!

        assertEquals(WorkspaceStatus.NEW, workspace.status)
        assertEquals(null, importStartedAt(), "the lease is cleared with the status")
        assertEquals(ImportJobStatus.FAILED.name, jobStatus(jobId), "the sweep reconciles the job row too")
    }

    @Test
    fun `leaves a live import lease alone`() {
        val jobId = beginImport()

        assertThrows<OperationNotAllowedException> {
            transactions.execute { workspaceService.requireWritable(ownerId(), workspaceId) }
        }
        assertEquals("IMPORTING", status())
        assertEquals(ImportJobStatus.RUNNING.name, jobStatus(jobId))
    }

    @Test
    fun `the sweep releases a workspace nobody is touching`() {
        val jobId = beginImport()
        expireLease()

        val released = transactions.execute { importLifecycleService.recoverAbandoned(10) }!!

        assertEquals(listOf(workspaceId), released)
        assertEquals("NEW", status())
        assertEquals(ImportJobStatus.FAILED.name, jobStatus(jobId))
    }

    @Test
    fun `the sweep passes over a live import`() {
        beginImport()

        assertTrue(transactions.execute { importLifecycleService.recoverAbandoned(10) }!!.isEmpty())
        assertEquals("IMPORTING", status())
    }

    @Test
    fun `an import that lost its lease cannot commit`() {
        val jobId = beginImport()
        expireLease()
        transactions.execute { importLifecycleService.recoverAbandoned(10) }

        assertThrows<ActionConflictException> {
            transactions.execute {
                importLifecycleService.succeed(ownerId(), workspaceId, jobId, NO_COUNTS, emptyList())
            }
        }
        assertEquals("NEW", status(), "the workspace stays released")
    }

    @Test
    fun `a stale import cannot commit over the import that replaced it`() {
        val stale = beginImport()
        expireLease()
        transactions.execute { importLifecycleService.recoverAbandoned(10) }
        val current = beginImport()

        assertThrows<ActionConflictException> {
            transactions.execute {
                importLifecycleService.succeed(ownerId(), workspaceId, stale, NO_COUNTS, emptyList())
            }
        }
        assertEquals("IMPORTING", status(), "the current import keeps the workspace")
        assertEquals("RUNNING", jobStatus(current))

        transactions.execute { importLifecycleService.succeed(ownerId(), workspaceId, current, NO_COUNTS, emptyList()) }
        assertEquals("ACTIVE", status())
    }

    @Test
    fun `a stale import failing does not release the import that replaced it`() {
        val stale = beginImport()
        expireLease()
        transactions.execute { importLifecycleService.recoverAbandoned(10) }
        val current = beginImport()

        importLifecycleService.fail(ownerId(), workspaceId, stale, "failed late", emptyList())

        assertEquals("IMPORTING", status(), "the current import keeps the workspace")
        assertEquals("RUNNING", jobStatus(current))
    }

    @Test
    fun `retries an import after its lease expired`() {
        beginImport()
        expireLease()

        val job = importFacade.importWorkspaceData(workspaceId, fullPayload())

        assertEquals(ImportJobStatus.SUCCEEDED, job.status)
        assertEquals("ACTIVE", status())
        assertEquals(2, count("t_import_jobs"), "the abandoned job is kept beside the one that worked")
    }

    // ---------------------------------------------------------------- fixtures

    /** Takes the workspace the way an import does, without running one. */
    private fun beginImport(): UUID = importLifecycleService.begin(
        userId = TestWorkspaces.ownerId(usersDAO),
        workspaceId = workspaceId,
        importer = ImporterDetails(name = IMPORTER_NAME, version = IMPORTER_VERSION)
    ).id

    private fun ownerId(): UUID = TestWorkspaces.ownerId(usersDAO)

    private fun expireLease() = jdbc.sql("UPDATE t_workspaces SET import_started_at = :startedAt WHERE id = :id")
        .param("id", workspaceId)
        .param("startedAt", Instant.now().minusSeconds(IMPORT_LEASE_TIME * 2).toSqlParam())
        .update()

    private fun jobStatus(jobId: UUID): String = jdbc.sql("SELECT status FROM t_import_jobs WHERE id = :id")
        .param("id", jobId).query(String::class.java).single()

    private fun version(): Long = jdbc.sql("SELECT version FROM t_workspaces WHERE id = :id")
        .param("id", workspaceId).query(Long::class.java).single()

    private fun importStartedAt(): Instant? = jdbc
        .sql("SELECT import_started_at FROM t_workspaces WHERE id = :id")
        .param("id", workspaceId)
        .query { rs, _ -> rs.getInstantOrNull("import_started_at") }
        .list()
        .single()

    private fun fullPayload() = envelope(
        ImportPayloadRequest(
            accounts = listOf(
                ImportAccountRequest(
                    id = CASH,
                    externalRef = "mok-account:1",
                    name = "Мои деньги",
                    currency = "EUR",
                    icon = null,
                    initialBalance = BigDecimal("100.0000"),
                    initialBalanceAt = OPENED_AT,
                ),
                ImportAccountRequest(
                    id = CARD,
                    externalRef = "mok-account:2",
                    name = "Наличные EUR",
                    currency = "EUR",
                    icon = null,
                    initialBalance = null,
                    initialBalanceAt = null,
                ),
            ),
            categories = listOf(
                ImportCategoryRequest(
                    id = FOOD,
                    externalRef = "mok-category:7",
                    name = "Еда вне дома",
                    kind = CategoryKind.EXPENSE,
                    parentId = null,
                    icon = null,
                ),
            ),
            operations = listOf(
                ImportOperationRequest(
                    id = LUNCH,
                    externalRef = "mok-op:11",
                    occurredAt = OCCURRED_AT,
                    amount = BigDecimal("42.0000"),
                    kind = OperationKind.EXPENSE,
                    accountId = CASH,
                    categoryId = FOOD,
                    comment = "lunch",
                ),
            ),
            transfers = listOf(
                ImportTransferRequest(
                    id = MOVE,
                    externalRef = "mok-transfer:3",
                    occurredAt = OCCURRED_AT,
                    source = ImportTransferLegRequest(accountId = CASH, amount = BigDecimal("30.0000")),
                    target = ImportTransferLegRequest(accountId = CARD, amount = BigDecimal("30.0000")),
                    comment = null,
                ),
            ),
            balanceAnchors = listOf(
                ImportBalanceAnchorRequest(
                    id = CLOSING,
                    externalRef = "mok-account:1",
                    accountId = CASH,
                    occurredAt = OCCURRED_AT.plusDays(1),
                    value = BigDecimal("28.0000"),
                ),
            ),
        )
    )

    private fun payloadWithArchivedAccount() = envelope(
        ImportPayloadRequest(
            accounts = listOf(
                ImportAccountRequest(
                    id = CARD,
                    externalRef = "mok-account:2",
                    name = "closed",
                    currency = "EUR",
                    icon = null,
                    archived = true,
                    initialBalance = BigDecimal("10.0000"),
                    initialBalanceAt = OPENED_AT,
                ),
            ),
            balanceAnchors = listOf(
                ImportBalanceAnchorRequest(
                    id = ZEROING,
                    externalRef = null,
                    accountId = CARD,
                    occurredAt = OCCURRED_AT,
                    value = BigDecimal.ZERO,
                ),
            ),
        )
    )

    /**
     * Passes the pre-pass and fails in the middle of dispatch: the account is already written when
     * the operation's command refuses an income under an expense category. Kind agreement is left
     * to the command path (2.21), which is what makes this a dispatch failure and not a refusal.
     */
    private fun payloadFailingAtDispatch() = envelope(
        ImportPayloadRequest(
            accounts = listOf(
                ImportAccountRequest(
                    id = CASH,
                    externalRef = null,
                    name = "cash",
                    currency = "EUR",
                    icon = null,
                    initialBalance = null,
                    initialBalanceAt = null,
                ),
            ),
            categories = listOf(category(FOOD, parentId = null)),
            operations = listOf(
                ImportOperationRequest(
                    id = LUNCH,
                    externalRef = null,
                    occurredAt = OCCURRED_AT,
                    amount = BigDecimal("1.0000"),
                    kind = OperationKind.INCOME,
                    accountId = CASH,
                    categoryId = FOOD,
                    comment = null,
                ),
            ),
        )
    )

    /** An operation pointing at an account no section defines — 2.21's hard failure. */
    private fun payloadWithDanglingAccount() = envelope(
        ImportPayloadRequest(
            accounts = listOf(
                ImportAccountRequest(
                    id = CASH,
                    externalRef = null,
                    name = "cash",
                    currency = "EUR",
                    icon = null,
                    initialBalance = null,
                    initialBalanceAt = null,
                ),
            ),
            operations = listOf(
                ImportOperationRequest(
                    id = LUNCH,
                    externalRef = null,
                    occurredAt = OCCURRED_AT,
                    amount = BigDecimal("1.0000"),
                    kind = OperationKind.EXPENSE,
                    accountId = NOWHERE,
                    categoryId = null,
                    comment = null,
                ),
            ),
        )
    )

    /** A version-4 category id — the one thing 2.20 refuses outright. */
    private fun payloadWithV4Ids() = envelope(
        ImportPayloadRequest(
            categories = listOf(
                ImportCategoryRequest(
                    id = BAD_CATEGORY,
                    externalRef = null,
                    name = "Еда",
                    kind = CategoryKind.EXPENSE,
                    parentId = null,
                    icon = null,
                ),
            ),
        )
    )

    /** A two-level tree under the seeded expense root, listed leaf first. */
    private fun payloadWithChildBeforeParent() = envelope(
        ImportPayloadRequest(categories = listOf(category(CAFE, parentId = FOOD), category(FOOD, parentId = null)))
    )

    private fun payloadWithParentCycle() = envelope(
        ImportPayloadRequest(categories = listOf(category(CAFE, parentId = FOOD), category(FOOD, parentId = CAFE)))
    )

    private fun payloadWithDanglingParent() = envelope(
        ImportPayloadRequest(categories = listOf(category(CAFE, parentId = NOWHERE)))
    )

    private fun category(id: UUID, parentId: UUID?) = ImportCategoryRequest(
        id = id,
        externalRef = null,
        // Category names are capped at 30 characters, so the id's tail rather than the whole id
        name = "category ${id.toString().takeLast(4)}",
        kind = CategoryKind.EXPENSE,
        parentId = parentId,
        icon = null,
    )

    private fun parentOf(categoryId: UUID): UUID? = jdbc.sql("SELECT parent_id FROM t_categories WHERE id = :id")
        .param("id", categoryId)
        .query(UUID::class.java)
        .single()

    private fun systemCategoryId(code: String): UUID =
        jdbc.sql("SELECT id FROM t_categories WHERE workspace_id = :ws AND system_code = :code")
            .param("ws", workspaceId)
            .param("code", code)
            .query(UUID::class.java)
            .single()

    private data class EventMarker(
        val aggregateType: String,
        val aggregateId: UUID,
        val importJobId: UUID?
    )

    private fun eventMarkers(): List<EventMarker> = jdbc.sql(
        "SELECT aggregate_type, aggregate_id, import_job_id FROM t_events WHERE workspace_id = :ws"
    ).param("ws", workspaceId)
        .query { rs, _ ->
            EventMarker(
                aggregateType = rs.getString("aggregate_type"),
                aggregateId = rs.getObject("aggregate_id", UUID::class.java),
                importJobId = rs.getObject("import_job_id", UUID::class.java),
            )
        }
        .list()

    private fun seededCategoryIds(): Set<UUID> =
        jdbc.sql("SELECT id FROM t_categories WHERE workspace_id = :ws AND system_code IS NOT NULL")
            .param("ws", workspaceId)
            .query(UUID::class.java)
            .list()
            .filterNotNull()
            .toSet()

    private fun envelope(payload: ImportPayloadRequest) =
        ImportEnvelopRequest(importerName = IMPORTER_NAME, importerVersion = IMPORTER_VERSION, payload = payload)

    private fun status(): String = jdbc.sql("SELECT status FROM t_workspaces WHERE id = :id")
        .param("id", workspaceId).query(String::class.java).single()

    private fun count(table: String): Int = jdbc.sql("SELECT count(*) FROM $table").query(Int::class.java).single()

    private fun jobRow(): Pair<String, Instant?> = jdbc.sql(
        "SELECT status, finished_at FROM t_import_jobs WHERE workspace_id = :ws"
    ).param("ws", workspaceId)
        .query { rs, _ -> rs.getString("status") to rs.getInstantOrNull("finished_at") }
        .single()

    private companion object {
        const val IMPORTER_NAME = "mok"
        const val IMPORTER_VERSION = "1.2.3"

        val NO_COUNTS = ImportJobStatistics(accounts = 0, categories = 0, operations = 0, transfers = 0, anchors = 0)

        val CASH: UUID = UUID.fromString("01930000-0000-7000-8000-00000000cca1")
        val CARD: UUID = UUID.fromString("01930000-0000-7000-8000-00000000cca2")
        val FOOD: UUID = UUID.fromString("01930000-0000-7000-8000-0000000000f0")
        val CAFE: UUID = UUID.fromString("01930000-0000-7000-8000-0000000000f1")

        // Every payload id must be version 7 (2.20), so none of these can be randomUUID().
        val LUNCH: UUID = UUID.fromString("01930000-0000-7000-8000-00000000001a")
        val MOVE: UUID = UUID.fromString("01930000-0000-7000-8000-00000000001b")
        val CLOSING: UUID = UUID.fromString("01930000-0000-7000-8000-00000000001c")
        val ZEROING: UUID = UUID.fromString("01930000-0000-7000-8000-00000000001d")

        /** An account id no section defines — the dangling reference 2.21 must catch. */
        val NOWHERE: UUID = UUID.fromString("01930000-0000-7000-8000-0000000000ff")

        /** Version 4: the nibble after the third dash is what `UUID.version()` reads. */
        val BAD_CATEGORY: UUID = UUID.fromString("01930000-0000-4000-8000-00000000dead")
        val OPENED_AT: OffsetDateTime = OffsetDateTime.parse("2023-01-01T09:00:00+01:00")
        val OCCURRED_AT: OffsetDateTime = OffsetDateTime.parse("2025-03-10T12:00:00+01:00")
    }
}

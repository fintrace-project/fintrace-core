package com.github.melancholic.fintrace.core.db

import org.flywaydb.core.api.FlywayException
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDateTime
import java.util.*
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** V0021: stored system times are re-read as wall-clock in FINTRACE_LEGACY_ZONE (§6.4). */
class SystemTimesMigrationTest {

    private val database = MigrationDatabase()

    @Test
    fun `migrates stored system times as wall-clock in the legacy zone`() {
        database.migrate(BEFORE, legacyZone = "")
        seedUserWorkspaceAndEvent()

        database.migrate(AFTER, legacyZone = LEGACY_ZONE)

        database.read { db ->
            // Winter and summer offsets differ, microseconds survive, and a late evening crosses midnight
            assertEquals(Instant.parse("2026-01-15T17:00:00Z"), db.instant("SELECT created_at FROM t_users"))
            assertEquals(Instant.parse("2026-01-15T17:00:00Z"), db.instant("SELECT created_at FROM t_workspaces"))
            assertEquals(Instant.parse("2026-07-01T16:00:00Z"), db.instant("SELECT updated_at FROM t_workspaces"))
            assertEquals(Instant.parse("2026-07-02T03:59:59.123456Z"), db.instant("SELECT touched_at FROM t_workspaces"))
            assertNull(db.instant("SELECT deleted_at FROM t_workspaces"))
            assertEquals(Instant.parse("2026-07-01T16:00:00Z"), db.instant("SELECT recorded_at FROM t_events"))
            assertEquals(
                LocalDateTime.parse("2026-07-01T12:00:00"),
                db.single("SELECT occurred_at FROM t_events") { it.getObject(1, LocalDateTime::class.java) },
                "business times are V0022's",
            )
        }
    }

    @Test
    fun `refuses without a legacy zone once a user exists`() {
        database.migrate(BEFORE, legacyZone = "")
        database.execute(INSERT_USER)

        val failure = assertFailsWith<FlywayException> { database.migrate(AFTER, legacyZone = "") }

        assertContains(failure.stackTraceToString(), "FINTRACE_LEGACY_ZONE must name the zone stored times were written in")
        assertUntouched()
    }

    @Test
    fun `refuses an unknown legacy zone`() {
        database.migrate(BEFORE, legacyZone = "")
        seedUserWorkspaceAndEvent()

        assertFailsWith<FlywayException> { database.migrate(AFTER, legacyZone = "Nowhere/Nowhere") }

        assertUntouched()
    }

    @Test
    fun `migrates an empty database without a legacy zone`() {
        database.migrate(AFTER, legacyZone = "")

        database.read { db ->
            assertEquals("timestamp with time zone", db.dataType("t_users", "created_at"))
            assertEquals("timestamp with time zone", db.dataType("t_events", "recorded_at"))
        }
    }

    private fun assertUntouched() = database.read { db ->
        assertEquals(BEFORE, db.schemaVersion())
        assertEquals("timestamp without time zone", db.dataType("t_users", "created_at"))
        assertEquals("timestamp without time zone", db.dataType("t_events", "recorded_at"))
    }

    private fun seedUserWorkspaceAndEvent() = database.execute(
        """
        $INSERT_USER;
        INSERT INTO t_workspaces (id, name, status, owner_id, default_currency, created_at, updated_at, version, touched_at)
        VALUES ('$WORKSPACE', 'workspace', 'ACTIVE', '$USER', 'EUR',
                '2026-01-15 12:00:00', '2026-07-01 12:00:00', 1, '2026-07-01 23:59:59.123456');
        INSERT INTO t_events (workspace_id, aggregate_type, aggregate_id, event_type, payload, occurred_at, recorded_at, recorded_by)
        VALUES ('$WORKSPACE', 'ACCOUNT', gen_random_uuid(), 'CREATED', '{}', '2026-07-01 12:00:00', '2026-07-01 12:00:00', '$USER');
        """,
    )

    private companion object {
        const val BEFORE = "0020"
        const val AFTER = "0021"

        // Any zone with distinct winter and summer offsets does: -05:00 and -04:00
        const val LEGACY_ZONE = "America/New_York"

        val USER: UUID = UUID.fromString("01930000-0000-7000-8000-00000000c001")
        val WORKSPACE: UUID = UUID.fromString("01930000-0000-7000-8000-00000000c002")

        val INSERT_USER = """
            INSERT INTO t_users (id, external_id, username, created_at)
            VALUES ('$USER', 'stub:migration', 'migration', '2026-01-15 12:00:00')
        """.trimIndent()
    }
}

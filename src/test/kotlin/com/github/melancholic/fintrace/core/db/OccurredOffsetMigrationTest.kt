package com.github.melancholic.fintrace.core.db

import org.flywaydb.core.api.FlywayException
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.*
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** V0022: each stored business time becomes an instant plus the offset the legacy zone had on its date (§6.4). */
class OccurredOffsetMigrationTest {

    private val database = MigrationDatabase()

    @Test
    fun `gives each operation the legacy zone's offset on its own date`() {
        seedBeforeV0022()

        database.migrate(AFTER, legacyZone = LEGACY_ZONE)

        assertOperation(WINTER, Instant.parse("2026-01-16T04:59:59Z"), -5)
        assertOperation(SUMMER, Instant.parse("2026-07-16T03:59:59.123456Z"), -4)
    }

    @Test
    fun `reads a changeover day's missing and repeated hour at the offset before the change`() {
        seedBeforeV0022()

        database.migrate(AFTER, legacyZone = LEGACY_ZONE)

        // PostgreSQL's rule, which the importer must share: the spring gap and the autumn overlap both standard time
        assertOperation(SPRING_GAP, Instant.parse("2026-03-08T07:30:00Z"), -5)
        assertOperation(AUTUMN_OVERLAP, Instant.parse("2026-11-01T06:30:00Z"), -5)
    }

    @Test
    fun `gives each anchor its offset and makes each event's occurred_at an instant`() {
        seedBeforeV0022()

        database.migrate(AFTER, legacyZone = LEGACY_ZONE)

        database.read { db ->
            assertEquals(Instant.parse("2026-07-15T16:00:00Z"), db.instant("SELECT occurred_at FROM t_balance_anchors"))
            assertEquals(-4 * HOUR, db.single("SELECT occurred_offset FROM t_balance_anchors") { it.getInt(1) })
            assertEquals(Instant.parse("2026-07-16T03:59:59.123456Z"), db.instant("SELECT occurred_at FROM t_events"))
        }
    }

    @Test
    fun `refuses without a legacy zone once an operation exists`() {
        seedBeforeV0022()

        val failure = assertFailsWith<FlywayException> { database.migrate(AFTER, legacyZone = "") }

        assertContains(failure.stackTraceToString(), "FINTRACE_LEGACY_ZONE must name the zone stored times were written in")
        database.read { db ->
            assertEquals(BEFORE, db.schemaVersion())
            assertEquals("timestamp without time zone", db.dataType("t_operations", "occurred_at"))
            assertNull(db.dataType("t_operations", "occurred_offset"))
        }
    }

    @Test
    fun `migrates an empty database without a legacy zone`() {
        database.migrate(AFTER, legacyZone = "")

        database.read { db ->
            listOf("t_operations", "t_balance_anchors").forEach { table ->
                assertEquals("timestamp with time zone", db.dataType(table, "occurred_at"), "$table.occurred_at")
                assertEquals("integer", db.dataType(table, "occurred_offset"), "$table.occurred_offset")
                assertEquals(
                    "NO",
                    db.single(
                        "SELECT is_nullable FROM information_schema.columns WHERE table_name = '$table' AND column_name = 'occurred_offset'",
                    ) { it.getString(1) },
                    "$table.occurred_offset",
                )
            }
            assertEquals("timestamp with time zone", db.dataType("t_events", "occurred_at"))
        }
    }

    private fun assertOperation(
        wallClock: String,
        instant: Instant,
        offsetHours: Int,
    ) = database.read { db ->
        val where = "WHERE comment = '$wallClock'"
        val offset = db.single("SELECT occurred_offset FROM t_operations $where") { it.getInt(1) }
        assertEquals(instant, db.instant("SELECT occurred_at FROM t_operations $where"), wallClock)
        assertEquals(offsetHours * HOUR, offset, wallClock)
        assertEquals(
            LocalDateTime.parse(wallClock.replace(' ', 'T')),
            instant.atOffset(ZoneOffset.ofTotalSeconds(offset)).toLocalDateTime(),
            "$wallClock reads back as the wall-clock value it was stored as",
        )
    }

    // Each operation's comment is its stored wall-clock value, so a failure names the row
    private fun seedBeforeV0022() {
        database.migrate(BEFORE, legacyZone = "")
        val operations = listOf(WINTER, SUMMER, SPRING_GAP, AUTUMN_OVERLAP).joinToString(";\n") {
            """
            INSERT INTO t_operations (id, workspace_id, amount, kind, account_id, category_id, comment, occurred_at, recorded_at)
            VALUES (gen_random_uuid(), '$WORKSPACE', -1, 'EXPENSE', '$ACCOUNT', '$CATEGORY', '$it', '$it', '$RECORDED_AT')
            """.trimIndent()
        }
        database.execute(
            """
            INSERT INTO t_users (id, external_id, username, created_at)
            VALUES ('$USER', 'stub:migration', 'migration', '$RECORDED_AT');
            INSERT INTO t_workspaces (id, name, status, owner_id, default_currency, created_at, updated_at, version)
            VALUES ('$WORKSPACE', 'workspace', 'ACTIVE', '$USER', 'EUR', '$RECORDED_AT', '$RECORDED_AT', 1);
            INSERT INTO t_accounts (id, workspace_id, name, currency, archived, recorded_at)
            VALUES ('$ACCOUNT', '$WORKSPACE', 'cash', 'EUR', false, '$RECORDED_AT');
            INSERT INTO t_categories (id, workspace_id, name, kind, archived, recorded_at)
            VALUES ('$CATEGORY', '$WORKSPACE', 'food', 'EXPENSE', false, '$RECORDED_AT');
            $operations;
            INSERT INTO t_balance_anchors (id, workspace_id, account_id, value, occurred_at, recorded_at)
            VALUES (gen_random_uuid(), '$WORKSPACE', '$ACCOUNT', 10, '2026-07-15 12:00:00', '$RECORDED_AT');
            INSERT INTO t_events (workspace_id, aggregate_type, aggregate_id, event_type, payload, occurred_at, recorded_at, recorded_by)
            VALUES ('$WORKSPACE', 'OPERATION', gen_random_uuid(), 'CREATED', '{}', '$SUMMER', '$RECORDED_AT', '$USER');
            """,
        )
    }

    private companion object {
        const val BEFORE = "0021"
        const val AFTER = "0022"
        const val HOUR = 3600

        // Any zone with distinct winter and summer offsets does: -05:00 and -04:00, changing on 03-08 and 11-01
        const val LEGACY_ZONE = "America/New_York"

        const val WINTER = "2026-01-15 23:59:59"
        const val SUMMER = "2026-07-15 23:59:59.123456"
        const val SPRING_GAP = "2026-03-08 02:30:00"
        const val AUTUMN_OVERLAP = "2026-11-01 01:30:00"
        const val RECORDED_AT = "2026-07-16 00:00:00+00"

        val USER: UUID = UUID.fromString("01930000-0000-7000-8000-00000000d001")
        val WORKSPACE: UUID = UUID.fromString("01930000-0000-7000-8000-00000000d002")
        val ACCOUNT: UUID = UUID.fromString("01930000-0000-7000-8000-00000000d003")
        val CATEGORY: UUID = UUID.fromString("01930000-0000-7000-8000-00000000d004")
    }
}

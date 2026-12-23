package com.github.melancholic.fintrace.core.db

import com.github.melancholic.fintrace.core.config.JacksonConfiguration
import com.github.melancholic.fintrace.core.domain.event.payload.EventPayload
import org.flywaydb.core.api.FlywayException
import org.junit.jupiter.api.Test
import tools.jackson.module.kotlin.jacksonMapperBuilder
import java.math.BigDecimal
import java.sql.Connection
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.*
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * V0023: every stored event's times rewritten in the shape its payload class reads, agreeing with the projections
 * V0022 migrated, and every figure still on the day it was on before (§6.4).
 */
class EventOffsetsMigrationTest {

    private val database = MigrationDatabase()

    @Test
    fun `every event reads as its payload class`() {
        seedAtV0020()

        database.migrate(MigrationDatabase.LATEST, legacyZone = LEGACY_ZONE)

        val payloads = database.read { db -> db.strings("SELECT payload::text FROM t_events") }
        assertEquals(10, payloads.size)
        payloads.forEach { mapper.readValue(it, EventPayload::class.java) }
    }

    @Test
    fun `occurredAt keeps its wall clock and gains its date's offset`() {
        seedAtV0020()

        database.migrate(MigrationDatabase.LATEST, legacyZone = LEGACY_ZONE)

        assertEquals("2026-01-15T23:59:59-05:00", occurredAt(WINTER_OP))
        assertEquals("2026-07-15T23:59:59.123456-04:00", occurredAt(SUMMER_OP))
        assertEquals("2026-07-15T23:00:00-04:00", occurredAt(TRANSFER))
        assertEquals("2026-01-01T12:00:00-05:00", occurredAt(ANCHOR))
        // The changeover hours at standard time, as V0022 read them
        assertEquals("2026-03-08T02:30:00-05:00", occurredAt(GAP_OP))
        assertEquals("2026-11-01T01:30:00-05:00", occurredAt(OVERLAP_OP))
    }

    @Test
    fun `recordedAt becomes the same moment in UTC`() {
        seedAtV0020()

        database.migrate(MigrationDatabase.LATEST, legacyZone = LEGACY_ZONE)

        assertEquals("2026-01-16T14:00:00Z", recordedAt(WINTER_OP))
        assertEquals("2026-07-16T04:00:00.5Z", recordedAt(SUMMER_OP))
        assertEquals("2026-01-01T17:00:00Z", recordedAt(CASH))
    }

    @Test
    fun `each projection row agrees with its latest event`() {
        seedAtV0020()

        database.migrate(MigrationDatabase.LATEST, legacyZone = LEGACY_ZONE)

        val rows = database.read { db ->
            db.rows(
                """
                SELECT p.occurred_at, p.occurred_offset, e.payload ->> 'occurredAt'
                FROM (SELECT occurred_at, occurred_offset, COALESCE(transfer_id, id) AS aggregate_id FROM t_operations
                      UNION ALL
                      SELECT occurred_at, occurred_offset, id FROM t_balance_anchors) p
                         JOIN (SELECT DISTINCT ON (aggregate_id) aggregate_id, payload
                               FROM t_events
                               ORDER BY aggregate_id, id DESC) e ON e.aggregate_id = p.aggregate_id
                """,
            ) { rs ->
                val projected = rs.getObject(1, OffsetDateTime::class.java)
                    .withOffsetSameInstant(ZoneOffset.ofTotalSeconds(rs.getInt(2)))
                projected to OffsetDateTime.parse(rs.getString(3))
            }
        }

        assertEquals(7, rows.size)
        rows.forEach { (projected, logged) -> assertEquals(projected, logged) }
    }

    @Test
    fun `every figure stays on the day it was on`() {
        seedAtV0020()

        database.migrate(MigrationDatabase.LATEST, legacyZone = LEGACY_ZONE)

        database.read { db ->
            assertEquals(BigDecimal("990.0000"), db.balanceAtEndOf(CASH, "2026-01-15"))
            assertEquals(BigDecimal("890.0000"), db.balanceAtEndOf(CASH, "2026-07-15"))
            assertEquals(BigDecimal("50.0000"), db.balanceAtEndOf(CARD, "2026-07-15"))
            assertEquals(BigDecimal("930.0000"), db.balanceAtEndOf(CASH, "2026-11-01"))

            assertEquals(
                listOf("2026-01-15", "2026-03-08", "2026-07-15", "2026-11-01").map(LocalDate::parse),
                db.rows(
                    """
                    SELECT DISTINCT day FROM fn_cashflow_series('$WORKSPACE', '2026-01-01', '2026-12-01', 'month',
                                                                '2027-01-01', NULL, true, false)
                    WHERE day IS NOT NULL ORDER BY day
                    """,
                ) { it.getObject(1, LocalDate::class.java) },
            )
            assertEquals(
                listOf(LocalDate.parse("2026-07-15") to BigDecimal("20.0000")),
                db.rows(
                    """
                    SELECT day, self_total FROM fn_category_totals('$WORKSPACE', 'EXPENSE', '2026-07-15', '2026-07-16',
                                                                   NULL, NULL, true)
                    WHERE category_id = '$FOOD'
                    """,
                ) { it.getObject(1, LocalDate::class.java) to it.getBigDecimal(2) },
            )
        }
    }

    @Test
    fun `refuses without a legacy zone and leaves the log as it was`() {
        seedAtV0020()

        assertFailsWith<FlywayException> { database.migrate(MigrationDatabase.LATEST, legacyZone = "") }

        database.read { db -> assertEquals(BEFORE, db.schemaVersion()) }
        assertEquals("2026-07-15T23:59:59.123456", occurredAt(SUMMER_OP))
        assertEquals("2026-07-16T00:00:00.5", recordedAt(SUMMER_OP))
    }

    private fun occurredAt(aggregate: UUID) = payloadField(aggregate, "occurredAt")

    private fun recordedAt(aggregate: UUID) = payloadField(aggregate, "recordedAt")

    private fun payloadField(aggregate: UUID, field: String): String = database.read { db ->
        db.single("SELECT payload ->> '$field' FROM t_events WHERE aggregate_id = '$aggregate'") { it.getString(1) }
    }

    private fun Connection.balanceAtEndOf(account: UUID, day: String): BigDecimal =
        single("SELECT fn_balance_at_end_of('$WORKSPACE', '$account', '$day')") { it.getBigDecimal(1) }

    private fun Connection.strings(sql: String): List<String> = rows(sql) { it.getString(1) }

    private fun <T> Connection.rows(sql: String, read: (java.sql.ResultSet) -> T): List<T> =
        createStatement().executeQuery(sql).use { rs -> generateSequence { if (rs.next()) read(rs) else null }.toList() }

    // Payloads as the pre-M10 Core wrote them: wall-clock times in the legacy zone, no offset
    private fun seedAtV0020() {
        database.migrate(BEFORE, legacyZone = "")
        database.execute(
            """
            INSERT INTO t_users (id, external_id, username, created_at)
            VALUES ('$USER', 'stub:migration', 'migration', '2026-01-01 12:00:00');
            INSERT INTO t_workspaces (id, name, status, owner_id, default_currency, created_at, updated_at, version, touched_at)
            VALUES ('$WORKSPACE', 'workspace', 'ACTIVE', '$USER', 'EUR', '2026-01-01 12:00:00', '2026-01-01 12:00:00', 1,
                    '2026-01-01 12:00:00');
            INSERT INTO t_accounts (id, workspace_id, name, currency, archived, recorded_at)
            VALUES ('$CASH', '$WORKSPACE', 'cash', 'EUR', false, '2026-01-01 12:00:00'),
                   ('$CARD', '$WORKSPACE', 'card', 'EUR', false, '2026-01-01 12:00:00');
            INSERT INTO t_categories (id, workspace_id, name, kind, archived, recorded_at)
            VALUES ('$FOOD', '$WORKSPACE', 'food', 'EXPENSE', false, '2026-01-01 12:00:00'),
                   ('$SALARY', '$WORKSPACE', 'salary', 'INCOME', false, '2026-01-01 12:00:00');
            INSERT INTO t_balance_anchors (id, workspace_id, account_id, value, occurred_at, recorded_at)
            VALUES ('$ANCHOR', '$WORKSPACE', '$CASH', 1000, '2026-01-01 12:00:00', '2026-01-01 12:00:00');
            INSERT INTO t_operations (id, workspace_id, amount, kind, account_id, category_id, occurred_at, recorded_at)
            VALUES ('$WINTER_OP', '$WORKSPACE', -10, 'EXPENSE', '$CASH', '$FOOD', '2026-01-15 23:59:59', '2026-01-16 09:00:00'),
                   ('$GAP_OP', '$WORKSPACE', -30, 'EXPENSE', '$CASH', '$FOOD', '2026-03-08 02:30:00', '2026-03-09 09:00:00'),
                   ('$SUMMER_OP', '$WORKSPACE', -20, 'EXPENSE', '$CASH', '$FOOD', '2026-07-15 23:59:59.123456', '2026-07-16 00:00:00.5'),
                   ('$OVERLAP_OP', '$WORKSPACE', 40, 'INCOME', '$CASH', '$SALARY', '2026-11-01 01:30:00', '2026-11-02 09:00:00');
            INSERT INTO t_operations (id, workspace_id, amount, kind, account_id, transfer_id, counterpart_id, occurred_at, recorded_at)
            VALUES ('$SOURCE_LEG', '$WORKSPACE', -50, 'TRANSFER', '$CASH', '$TRANSFER', '$TARGET_LEG', '2026-07-15 23:00:00', '2026-07-16 09:00:00'),
                   ('$TARGET_LEG', '$WORKSPACE', 50, 'TRANSFER', '$CARD', '$TRANSFER', '$SOURCE_LEG', '2026-07-15 23:00:00', '2026-07-16 09:00:00');
            ${account(CASH, "cash")}
            ${account(CARD, "card")}
            ${category(FOOD, "food", "EXPENSE")}
            ${category(SALARY, "salary", "INCOME")}
            ${anchor()}
            ${operation(WINTER_OP, "-10.0000", "EXPENSE", FOOD, "2026-01-15T23:59:59", "2026-01-16T09:00:00")}
            ${operation(GAP_OP, "-30.0000", "EXPENSE", FOOD, "2026-03-08T02:30:00", "2026-03-09T09:00:00")}
            ${operation(SUMMER_OP, "-20.0000", "EXPENSE", FOOD, "2026-07-15T23:59:59.123456", "2026-07-16T00:00:00.5")}
            ${operation(OVERLAP_OP, "40.0000", "INCOME", SALARY, "2026-11-01T01:30:00", "2026-11-02T09:00:00")}
            ${transfer()}
            """,
        )
    }

    private fun event(
        aggregateType: String,
        aggregate: UUID,
        occurredAt: String,
        payload: String
    ) = """
        INSERT INTO t_events (workspace_id, aggregate_type, aggregate_id, event_type, payload, occurred_at, recorded_at, recorded_by)
        VALUES ('$WORKSPACE', '$aggregateType', '$aggregate', 'CREATED', '$payload', '${occurredAt.replace('T', ' ')}',
                '2026-07-16 09:00:00', '$USER');
    """

    private fun account(id: UUID, name: String) = event(
        "ACCOUNT",
        id,
        "2026-01-01T12:00:00",
        """{"type":"account.created.v1","id":"$id","workspaceId":"$WORKSPACE","name":"$name","currency":"EUR",
           "archived":false,"icon":null,"recordedAt":"2026-01-01T12:00:00","externalRef":null,"version":1}""",
    )

    private fun category(
        id: UUID,
        name: String,
        kind: String
    ) = event(
        "CATEGORY",
        id,
        "2026-01-01T12:00:00",
        """{"type":"category.created.v1","id":"$id","workspaceId":"$WORKSPACE","parentId":null,"name":"$name",
           "kind":"$kind","icon":null,"archived":false,"systemCode":null,"recordedAt":"2026-01-01T12:00:00",
           "externalRef":null,"version":1}""",
    )

    // Anchor events are stored under their class name, not a TYPE constant
    private fun anchor() = event(
        "BALANCE_ANCHOR",
        ANCHOR,
        "2026-01-01T12:00:00",
        """{"type":"BalanceAnchorCreatedV1","id":"$ANCHOR","workspaceId":"$WORKSPACE","accountId":"$CASH",
           "value":1000.0000,"occurredAt":"2026-01-01T12:00:00","recordedAt":"2026-01-01T12:00:00",
           "externalRef":null,"version":1}""",
    )

    private fun operation(
        id: UUID,
        amount: String,
        kind: String,
        category: UUID,
        occurredAt: String,
        recordedAt: String
    ) = event(
        "OPERATION",
        id,
        occurredAt,
        """{"type":"operation.created.v1","id":"$id","workspaceId":"$WORKSPACE","amount":$amount,
               "occurredAt":"$occurredAt","recordedAt":"$recordedAt","accountId":"$CASH","kind":"$kind",
               "categoryId":"$category","transferId":null,"counterpartId":null,"externalRef":null,"comment":null,
               "version":1}""",
    )

    private fun transfer() = event(
        "TRANSFER",
        TRANSFER,
        "2026-07-15T23:00:00",
        """{"type":"transfer.created.v1","id":"$TRANSFER","workspaceId":"$WORKSPACE","occurredAt":"2026-07-15T23:00:00",
           "recordedAt":"2026-07-16T09:00:00",
           "source":{"operationId":"$SOURCE_LEG","accountId":"$CASH","amount":-50.0000},
           "target":{"operationId":"$TARGET_LEG","accountId":"$CARD","amount":50.0000},
           "comment":null,"externalRef":null,"version":1}""",
    )

    private companion object {
        const val BEFORE = "0020"

        // Any zone with distinct winter and summer offsets does: -05:00 and -04:00, changing on 03-08 and 11-01
        const val LEGACY_ZONE = "America/New_York"

        val mapper = jacksonMapperBuilder().addModule(JacksonConfiguration().microsecondTimestamps()).build()

        val USER: UUID = UUID.fromString("01930000-0000-7000-8000-00000000e001")
        val WORKSPACE: UUID = UUID.fromString("01930000-0000-7000-8000-00000000e002")
        val CASH: UUID = UUID.fromString("01930000-0000-7000-8000-00000000e003")
        val CARD: UUID = UUID.fromString("01930000-0000-7000-8000-00000000e004")
        val FOOD: UUID = UUID.fromString("01930000-0000-7000-8000-00000000e005")
        val SALARY: UUID = UUID.fromString("01930000-0000-7000-8000-00000000e006")
        val ANCHOR: UUID = UUID.fromString("01930000-0000-7000-8000-00000000e007")
        val WINTER_OP: UUID = UUID.fromString("01930000-0000-7000-8000-00000000e008")
        val GAP_OP: UUID = UUID.fromString("01930000-0000-7000-8000-00000000e009")
        val SUMMER_OP: UUID = UUID.fromString("01930000-0000-7000-8000-00000000e00a")
        val OVERLAP_OP: UUID = UUID.fromString("01930000-0000-7000-8000-00000000e00b")
        val TRANSFER: UUID = UUID.fromString("01930000-0000-7000-8000-00000000e00c")
        val SOURCE_LEG: UUID = UUID.fromString("01930000-0000-7000-8000-00000000e00d")
        val TARGET_LEG: UUID = UUID.fromString("01930000-0000-7000-8000-00000000e00e")
    }
}

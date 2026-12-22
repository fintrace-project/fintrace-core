package com.github.melancholic.fintrace.core.db

import org.flywaydb.core.Flyway
import org.flywaydb.core.api.FlywayException
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import java.sql.Connection
import java.sql.DriverManager
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.util.*
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** V0021: stored system times are re-read as wall-clock in FINTRACE_LEGACY_ZONE (§6.4). */
@Testcontainers
class SystemTimesMigrationTest {

    private lateinit var url: String

    @BeforeEach
    fun freshDatabase() {
        val name = "v0021_${UUID.randomUUID().toString().replace("-", "")}"
        connect(postgres.jdbcUrl).use { it.createStatement().execute("CREATE DATABASE $name") }
        url = "jdbc:postgresql://${postgres.host}:${postgres.getMappedPort(5432)}/$name"
    }

    @Test
    fun `migrates stored system times as wall-clock in the legacy zone`() {
        migrate(BEFORE, legacyZone = "")
        seedUserWorkspaceAndEvent()

        migrate(LATEST, legacyZone = LEGACY_ZONE)

        connect(url).use { db ->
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
        migrate(BEFORE, legacyZone = "")
        connect(url).use { it.createStatement().execute(INSERT_USER) }

        val failure = assertFailsWith<FlywayException> { migrate(LATEST, legacyZone = "") }

        assertContains(failure.stackTraceToString(), "FINTRACE_LEGACY_ZONE must name the zone stored times were written in")
        assertUntouched()
    }

    @Test
    fun `refuses an unknown legacy zone`() {
        migrate(BEFORE, legacyZone = "")
        seedUserWorkspaceAndEvent()

        assertFailsWith<FlywayException> { migrate(LATEST, legacyZone = "Nowhere/Nowhere") }

        assertUntouched()
    }

    @Test
    fun `migrates an empty database without a legacy zone`() {
        migrate(LATEST, legacyZone = "")

        connect(url).use { db ->
            assertEquals("timestamp with time zone", db.dataType("t_users", "created_at"))
            assertEquals("timestamp with time zone", db.dataType("t_events", "recorded_at"))
        }
    }

    private fun assertUntouched() = connect(url).use { db ->
        assertEquals("0020", db.single("SELECT max(version) FROM flyway_schema_history WHERE success") { it.getString(1) })
        assertEquals("timestamp without time zone", db.dataType("t_users", "created_at"))
        assertEquals("timestamp without time zone", db.dataType("t_events", "recorded_at"))
    }

    private fun migrate(target: String, legacyZone: String) {
        Flyway.configure()
            .dataSource(url, postgres.username, postgres.password)
            .locations("classpath:db/migration")
            .placeholders(mapOf("legacyZone" to legacyZone))
            .group(true)
            .target(target)
            .load()
            .migrate()
    }

    private fun seedUserWorkspaceAndEvent() = connect(url).use {
        it.createStatement().execute(
            """
            $INSERT_USER;
            INSERT INTO t_workspaces (id, name, status, owner_id, default_currency, created_at, updated_at, version, touched_at)
            VALUES ('$WORKSPACE', 'workspace', 'ACTIVE', '$USER', 'EUR',
                    '2026-01-15 12:00:00', '2026-07-01 12:00:00', 1, '2026-07-01 23:59:59.123456');
            INSERT INTO t_events (workspace_id, aggregate_type, aggregate_id, event_type, payload, occurred_at, recorded_at, recorded_by)
            VALUES ('$WORKSPACE', 'ACCOUNT', gen_random_uuid(), 'CREATED', '{}', '2026-07-01 12:00:00', '2026-07-01 12:00:00', '$USER');
            """,
        )
    }

    private fun connect(jdbcUrl: String): Connection = DriverManager.getConnection(jdbcUrl, postgres.username, postgres.password)

    private fun <T> Connection.single(sql: String, read: (java.sql.ResultSet) -> T): T = createStatement().executeQuery(sql).use { rs ->
        check(rs.next()) { "no row for $sql" }
        read(rs)
    }

    private fun Connection.instant(sql: String): Instant? = single(sql) { it.getObject(1, OffsetDateTime::class.java)?.toInstant() }

    private fun Connection.dataType(table: String, column: String): String = single(
        "SELECT data_type FROM information_schema.columns WHERE table_name = '$table' AND column_name = '$column'",
    ) { it.getString(1) }

    private companion object {
        @Container
        @JvmStatic
        val postgres = PostgreSQLContainer(DockerImageName.parse("postgres:18"))

        const val BEFORE = "0020"
        const val LATEST = "latest"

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

package com.github.melancholic.fintrace.core.db

import org.flywaydb.core.Flyway
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet
import java.time.Instant
import java.time.OffsetDateTime
import java.util.*

/** A fresh database on a shared container, migrated step by step as `application.yml` configures Flyway. */
internal class MigrationDatabase {
    private val url: String

    init {
        val name = "migration_${UUID.randomUUID().toString().replace("-", "")}"
        connect(postgres.jdbcUrl).use { it.createStatement().execute("CREATE DATABASE $name") }
        url = "jdbc:postgresql://${postgres.host}:${postgres.getMappedPort(5432)}/$name"
    }

    fun migrate(target: String, legacyZone: String) {
        Flyway.configure()
            .dataSource(url, postgres.username, postgres.password)
            .locations("classpath:db/migration")
            .placeholders(mapOf("legacyZone" to legacyZone))
            .group(true)
            .target(target)
            // Repeatables are written against the latest schema, so a step short of it leaves them out
            .apply { if (target != LATEST) repeatableSqlMigrationPrefix("SKIPPED") }
            .load()
            .migrate()
    }

    fun execute(sql: String) = connect(url).use { it.createStatement().execute(sql) }

    fun <T> read(block: (Connection) -> T): T = connect(url).use(block)

    private fun connect(jdbcUrl: String): Connection = DriverManager.getConnection(jdbcUrl, postgres.username, postgres.password)

    companion object {
        const val LATEST = "latest"

        private val postgres: PostgreSQLContainer by lazy { PostgreSQLContainer(DockerImageName.parse("postgres:18")).apply { start() } }
    }
}

internal fun <T> Connection.single(sql: String, read: (ResultSet) -> T): T = createStatement().executeQuery(sql).use { rs ->
    check(rs.next()) { "no row for $sql" }
    read(rs)
}

internal fun Connection.instant(sql: String): Instant? = single(sql) { it.getObject(1, OffsetDateTime::class.java)?.toInstant() }

internal fun Connection.dataType(table: String, column: String): String? = single(
    "SELECT max(data_type) FROM information_schema.columns WHERE table_name = '$table' AND column_name = '$column'",
) { it.getString(1) }

internal fun Connection.schemaVersion(): String = single("SELECT max(version) FROM flyway_schema_history WHERE success") { it.getString(1) }

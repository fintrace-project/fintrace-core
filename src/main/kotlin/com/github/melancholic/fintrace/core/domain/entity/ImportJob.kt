package com.github.melancholic.fintrace.core.domain.entity

import java.time.LocalDateTime
import java.util.*

sealed interface ImportJobInfo {
    val id: UUID
    val workspaceId: UUID
    val status: ImportJobStatus
    val startedBy: UUID
    val startedAt: LocalDateTime
    val finishedAt: LocalDateTime?
    val importerName: String
    val importerVersion: String
}

data class ImportJobHeader(
    override val id: UUID,
    override val workspaceId: UUID,
    override val status: ImportJobStatus,
    override val startedBy: UUID,
    override val startedAt: LocalDateTime,
    override val finishedAt: LocalDateTime?,
    override val importerName: String,
    override val importerVersion: String
) : ImportJobInfo

data class ImportJob(
    override val id: UUID,
    override val workspaceId: UUID,
    override val status: ImportJobStatus,
    override val startedBy: UUID,
    override val startedAt: LocalDateTime,
    override val finishedAt: LocalDateTime?,
    override val importerName: String,
    override val importerVersion: String,
    val message: String?,
    val accounts: Int = 0,
    val categories: Int = 0,
    val operations: Int = 0,
    val transfers: Int = 0,
    val anchors: Int = 0,
    val diagnostics: List<ImportDiagnostic> = listOf(),
    val problems: List<ImportProblem> = listOf()
) : ImportJobInfo {
    fun counts() = ImportJobStatistics(
        accounts = accounts,
        categories = categories,
        operations = operations,
        transfers = transfers,
        anchors = anchors
    )
}

enum class ImportJobStatus {
    RUNNING,
    SUCCEEDED,
    FAILED
}

data class ImportDiagnostic(
    val severity: ImportDiagnosticSeverity,
    val code: ImportDiagnosticCode,
    val count: Long,
    val detail: String?
)

@Suppress("unused")
// API Contract
enum class ImportDiagnosticSeverity {
    WARNING,
    ERROR
}

@Suppress("unused")
// API Contract
enum class ImportDiagnosticCode {
    UNSUPPORTED_RECORD,
    UNKNOWN_CURRENCY,
    UNRESOLVED_REFERENCE,
    SOURCE_ANOMALY
}

data class ImportJobStatistics(
    val accounts: Int = 0,
    val categories: Int = 0,
    val operations: Int = 0,
    val transfers: Int = 0,
    val anchors: Int = 0
)

data class ImporterDetails(
    val name: String,
    val version: String
)

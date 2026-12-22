package com.github.melancholic.fintrace.core.domain.entity

import java.time.Instant
import java.util.*

data class Workspace(
    val id: UUID,
    val name: String,
    val status: WorkspaceStatus,
    val ownerId: UUID,
    val defaultCurrency: String,
    val createdAt: Instant,
    val updatedAt: Instant,
    val touchedAt: Instant? = null,
    val version: Long,
    val deletedAt: Instant?,
    val importStartedAt: Instant? = null
)

data class WorkspacePurgeData(
    val id: UUID,
    val version: Long,
    val deletedAt: Instant,
    val numOfEvents: Long,
    val numOfOperations: Long,
    val numOfAccounts: Long,
    val numOfCategories: Long,
    val numOfBalanceAnchors: Long
)

enum class WorkspaceStatus {
    NEW,
    IMPORTING,
    ACTIVE,
    ARCHIVED,
    DELETED
}

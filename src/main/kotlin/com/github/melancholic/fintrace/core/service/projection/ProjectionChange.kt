package com.github.melancholic.fintrace.core.service.projection

import com.github.melancholic.fintrace.core.domain.projection.Projection
import java.time.LocalDateTime
import java.util.*

sealed interface ProjectionChange {
    data class Create(
        val rows: List<Projection>
    ) : ProjectionChange
    data class Update(
        val rows: List<Projection>
    ) : ProjectionChange
    data class Remove(
        val target: ProjectionTarget,
        val workspaceId: UUID,
        val ids: Set<UUID>
    ) : ProjectionChange
    data class Touch(
        val target: ProjectionTarget,
        val workspaceId: UUID,
        val ids: Set<UUID>,
        val touchedAt: LocalDateTime
    ) : ProjectionChange
}

enum class ProjectionTarget { OPERATION, ACCOUNT, CATEGORY, BALANCE_ANCHOR }

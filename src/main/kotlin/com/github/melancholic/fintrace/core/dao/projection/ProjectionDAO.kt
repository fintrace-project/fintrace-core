package com.github.melancholic.fintrace.core.dao.projection

import com.github.melancholic.fintrace.core.domain.projection.Projection
import com.github.melancholic.fintrace.core.domain.projection.TouchableProjection
import com.github.melancholic.fintrace.core.service.projection.ProjectionTarget
import java.time.LocalDateTime
import java.util.*

sealed interface ProjectionDAO<P : Projection> {
    fun supportedClass(): Class<P>
    fun projectionTarget(): ProjectionTarget

    fun create(projection: P): UUID
    fun update(projection: P): P
    fun removeAll(workspaceId: UUID)
    fun remove(workspaceId: UUID, ids: Set<UUID>)
    fun getById(workspaceId: UUID, id: UUID): P
}

sealed interface TouchableProjectionDAO<P : TouchableProjection> : ProjectionDAO<P> {
    fun touch(
        workspaceId: UUID,
        ids: Set<UUID>,
        touchedAt: LocalDateTime
    )
}

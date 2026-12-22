package com.github.melancholic.fintrace.core.domain.event

import com.github.melancholic.fintrace.core.domain.event.payload.EventPayload
import com.github.melancholic.fintrace.core.service.projection.ProjectionChange
import java.time.Instant
import java.time.LocalDateTime
import java.util.*

data class Event(
    val id: Long,
    val workspaceId: UUID,
    val entityType: EntityType,
    val entityId: UUID,
    val eventType: EventType,
    val payload: EventPayload,
    val occurredAt: LocalDateTime,
    val recordedAt: Instant,
    val recordedBy: UUID,
    val importJobId: UUID?
)

enum class EntityType {
    OPERATION,
    ACCOUNT,
    CATEGORY,
    TRANSFER,
    BALANCE_ANCHOR
}

enum class EventType {
    CREATED,
    REVISED,
    CANCELLED,
}

fun Event.projectionChanges(): List<ProjectionChange> {
    val projections = mutableListOf(payload.projectionChange())
    touchedAt()?.let { at ->
        payload.touchedIds().forEach { (target, ids) ->
            projections.add(
                ProjectionChange.Touch(
                    target = target,
                    workspaceId = workspaceId,
                    ids = ids,
                    touchedAt = at
                )
            )
        }
    }
    return projections
}

fun Event.touchedAt(): Instant? = if (importJobId == null) recordedAt else null

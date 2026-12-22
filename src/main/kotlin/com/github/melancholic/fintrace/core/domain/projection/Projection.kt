package com.github.melancholic.fintrace.core.domain.projection

import java.time.Instant
import java.time.LocalDateTime
import java.util.*

sealed interface Projection {
    val id: UUID
    val workspaceId: UUID
    val recordedAt: Instant
}

sealed interface TemporalProjection : Projection {
    val occurredAt: LocalDateTime
}

sealed interface TouchableProjection : Projection {
    val touchedAt: Instant?
}

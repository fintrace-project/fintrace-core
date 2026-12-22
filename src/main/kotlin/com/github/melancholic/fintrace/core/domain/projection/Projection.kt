package com.github.melancholic.fintrace.core.domain.projection

import java.time.Instant
import java.time.OffsetDateTime
import java.util.*

sealed interface Projection {
    val id: UUID
    val workspaceId: UUID
    val recordedAt: Instant
}

sealed interface TemporalProjection : Projection {
    val occurredAt: OffsetDateTime
}

sealed interface TouchableProjection : Projection {
    val touchedAt: Instant?
}

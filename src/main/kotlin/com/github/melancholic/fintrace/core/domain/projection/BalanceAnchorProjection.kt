package com.github.melancholic.fintrace.core.domain.projection

import java.math.BigDecimal
import java.time.Instant
import java.time.OffsetDateTime
import java.util.*

data class BalanceAnchorProjection(
    override val id: UUID,
    override val workspaceId: UUID,
    val accountId: UUID,
    val value: BigDecimal,
    override val occurredAt: OffsetDateTime,
    val externalRef: String?,
    override val recordedAt: Instant
) : TemporalProjection

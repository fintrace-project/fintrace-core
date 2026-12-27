package com.github.melancholic.fintrace.core.api.v1.dto

import com.github.melancholic.fintrace.core.validation.UUIDv7
import java.math.BigDecimal
import java.time.Instant
import java.time.OffsetDateTime
import java.util.*

data class CreateBalanceAnchorRequest(
    @UUIDv7
    val id: UUID? = null,
    val value: BigDecimal,
    val occurredAt: OffsetDateTime?,
)

data class BalanceAnchorResponse(
    val id: UUID,
    val workspaceId: UUID,
    val accountId: UUID,
    val value: BigDecimal,
    val difference: BigDecimal?,
    val occurredAt: OffsetDateTime,
    val recordedAt: Instant,
)

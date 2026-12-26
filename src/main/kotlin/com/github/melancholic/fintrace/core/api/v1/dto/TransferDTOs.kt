package com.github.melancholic.fintrace.core.api.v1.dto

import com.github.melancholic.fintrace.core.validation.UUIDv7
import jakarta.validation.Valid
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Positive
import org.hibernate.validator.constraints.Length
import java.math.BigDecimal
import java.time.Instant
import java.time.OffsetDateTime
import java.util.*

data class CreateTransferRequest(
    @UUIDv7
    val transferId: UUID? = null,
    @NotNull
    val occurredAt: OffsetDateTime,
    @Valid
    @NotNull
    val source: TransferLegRequest,
    @Valid
    @NotNull
    val target: TransferLegRequest,
    @Length(max = 255)
    val comment: String?
)

data class UpdateTransferRequest(
    @NotNull
    val occurredAt: OffsetDateTime,
    @Valid
    @NotNull
    val source: TransferLegRequest,
    @Valid
    @NotNull
    val target: TransferLegRequest,
    @Length(max = 255)
    val comment: String?
)

data class TransferLegRequest(
    @NotNull
    val accountId: UUID,
    @Positive
    @NotNull
    val amount: BigDecimal
)

data class TransferResponse(
    val id: UUID,
    val workspaceId: UUID,
    val occurredAt: OffsetDateTime,
    val recordedAt: Instant,
    val comment: String?,
    val source: TransferLegResponse,
    val target: TransferLegResponse,
    val rate: BigDecimal
)

data class TransferLegResponse(
    val operationId: UUID,
    val accountId: UUID,
    val currency: String,
    val amount: BigDecimal
)

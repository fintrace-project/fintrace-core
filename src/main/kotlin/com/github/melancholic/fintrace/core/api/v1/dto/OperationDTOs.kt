package com.github.melancholic.fintrace.core.api.v1.dto

import com.github.melancholic.fintrace.core.domain.entity.OperationKind
import com.github.melancholic.fintrace.core.validation.UUIDv7
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Positive
import org.hibernate.validator.constraints.Length
import java.math.BigDecimal
import java.time.Instant
import java.time.OffsetDateTime
import java.util.*

data class CreateOperationRequest(
    @UUIDv7
    val id: UUID? = null,
    @Positive
    @NotNull
    val amount: BigDecimal,
    @NotNull
    val occurredAt: OffsetDateTime,
    @NotNull
    val kind: OperationKind,
    @NotNull
    val accountId: UUID,
    val categoryId: UUID?,
    @Length(max = 255)
    val comment: String?
)

data class UpdateOperationRequest(
    @Positive
    val amount: BigDecimal,
    @NotNull
    val occurredAt: OffsetDateTime,
    @NotNull
    val kind: OperationKind,
    @NotNull
    val accountId: UUID,
    val categoryId: UUID,
    @Length(max = 255)
    val comment: String?
)

data class OperationResponse(
    val id: UUID,
    val workspaceId: UUID,
    val accountId: UUID,
    val categoryId: UUID?,
    val transferId: UUID?,
    val amount: BigDecimal,
    val occurredAt: OffsetDateTime,
    val recordedAt: Instant,
    val kind: OperationKind,
    val counterpartId: UUID?,
    val comment: String?,
    val externalRef: String?
)

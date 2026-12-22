package com.github.melancholic.fintrace.core.domain.event

import com.github.melancholic.fintrace.core.domain.entity.CategoryKind
import com.github.melancholic.fintrace.core.domain.entity.OperationKind
import com.github.melancholic.fintrace.core.domain.event.payload.AccountCreatedV1
import com.github.melancholic.fintrace.core.domain.event.payload.AccountRevisedV1
import com.github.melancholic.fintrace.core.domain.event.payload.BalanceAnchorCanceledV1
import com.github.melancholic.fintrace.core.domain.event.payload.BalanceAnchorCreatedV1
import com.github.melancholic.fintrace.core.domain.event.payload.CategoryCreatedV1
import com.github.melancholic.fintrace.core.domain.event.payload.CategoryRevisedV1
import com.github.melancholic.fintrace.core.domain.event.payload.EventPayload
import com.github.melancholic.fintrace.core.domain.event.payload.OperationCanceledV1
import com.github.melancholic.fintrace.core.domain.event.payload.OperationCreatedV1
import com.github.melancholic.fintrace.core.domain.event.payload.OperationRevisedV1
import com.github.melancholic.fintrace.core.domain.event.payload.TransferCanceledV1
import com.github.melancholic.fintrace.core.domain.event.payload.TransferCreatedV1
import com.github.melancholic.fintrace.core.domain.event.payload.TransferLegPayload
import com.github.melancholic.fintrace.core.domain.event.payload.TransferRevisedV1
import java.math.BigDecimal
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.*

/** One payload of every V1 class, for tests that must hold for each of them. */
internal object SamplePayloads {
    val WORKSPACE: UUID = UUID.fromString("01930000-0000-7000-8000-00000000a001")
    val ACCOUNT: UUID = UUID.fromString("01930000-0000-7000-8000-00000000a002")
    val OTHER_ACCOUNT: UUID = UUID.fromString("01930000-0000-7000-8000-00000000a003")
    val CATEGORY: UUID = UUID.fromString("01930000-0000-7000-8000-00000000a004")
    val OPERATION: UUID = UUID.fromString("01930000-0000-7000-8000-00000000a005")
    val TRANSFER: UUID = UUID.fromString("01930000-0000-7000-8000-00000000a006")
    val SOURCE_LEG: UUID = UUID.fromString("01930000-0000-7000-8000-00000000a007")
    val TARGET_LEG: UUID = UUID.fromString("01930000-0000-7000-8000-00000000a008")
    val ANCHOR: UUID = UUID.fromString("01930000-0000-7000-8000-00000000a009")
    val OCCURRED_AT: OffsetDateTime = OffsetDateTime.of(2026, 3, 15, 14, 30, 0, 0, ZoneOffset.ofHours(1))
    val RECORDED_AT: Instant = Instant.parse("2026-03-16T09:00:00Z")

    val operationCreated = OperationCreatedV1(
        id = OPERATION, workspaceId = WORKSPACE, amount = BigDecimal("-10.0000"), occurredAt = OCCURRED_AT,
        recordedAt = RECORDED_AT, accountId = ACCOUNT, kind = OperationKind.EXPENSE, categoryId = CATEGORY,
        transferId = null, counterpartId = null, externalRef = null, comment = null,
    )
    val operationRevised = OperationRevisedV1(
        id = OPERATION, workspaceId = WORKSPACE, amount = BigDecimal("-12.0000"), occurredAt = OCCURRED_AT,
        recordedAt = RECORDED_AT, accountId = ACCOUNT, kind = OperationKind.EXPENSE, categoryId = CATEGORY,
        transferId = null, counterpartId = null, externalRef = null, comment = null,
    )
    val operationCanceled = OperationCanceledV1(id = OPERATION, workspaceId = WORKSPACE, recordedAt = RECORDED_AT)

    val accountCreated = AccountCreatedV1(
        id = ACCOUNT,
        workspaceId = WORKSPACE,
        name = "cash",
        currency = "EUR",
        archived = false,
        icon = null,
        recordedAt = RECORDED_AT,
        externalRef = null,
    )
    val accountRevised = AccountRevisedV1(
        id = ACCOUNT,
        workspaceId = WORKSPACE,
        name = "wallet",
        currency = "EUR",
        archived = false,
        icon = null,
        recordedAt = RECORDED_AT,
        externalRef = null,
    )

    val categoryCreated = CategoryCreatedV1(
        id = CATEGORY, workspaceId = WORKSPACE, parentId = null, name = "Food", kind = CategoryKind.EXPENSE,
        icon = null, archived = false, systemCode = null, recordedAt = RECORDED_AT, externalRef = null,
    )
    val categoryRevised = CategoryRevisedV1(
        id = CATEGORY, workspaceId = WORKSPACE, parentId = null, name = "Food", kind = CategoryKind.EXPENSE,
        icon = null, archived = true, systemCode = null, recordedAt = RECORDED_AT, externalRef = null,
    )

    private val source = TransferLegPayload(operationId = SOURCE_LEG, accountId = ACCOUNT, amount = BigDecimal("-30.0000"))
    private val target = TransferLegPayload(operationId = TARGET_LEG, accountId = OTHER_ACCOUNT, amount = BigDecimal("30.0000"))

    val transferCreated = TransferCreatedV1(
        id = TRANSFER,
        workspaceId = WORKSPACE,
        occurredAt = OCCURRED_AT,
        recordedAt = RECORDED_AT,
        source = source,
        target = target,
        comment = null,
        externalRef = null,
    )
    val transferRevised = TransferRevisedV1(
        id = TRANSFER,
        workspaceId = WORKSPACE,
        occurredAt = OCCURRED_AT,
        recordedAt = RECORDED_AT,
        source = source,
        target = target,
        comment = "revised",
        externalRef = null,
    )
    val transferCanceled = TransferCanceledV1(
        id = TRANSFER,
        workspaceId = WORKSPACE,
        legIds = setOf(SOURCE_LEG, TARGET_LEG),
        recordedAt = RECORDED_AT,
    )

    val anchorCreated = BalanceAnchorCreatedV1(
        id = ANCHOR,
        workspaceId = WORKSPACE,
        accountId = ACCOUNT,
        value = BigDecimal("100.0000"),
        occurredAt = OCCURRED_AT,
        recordedAt = RECORDED_AT,
        externalRef = null,
    )
    val anchorCanceled = BalanceAnchorCanceledV1(
        id = ANCHOR,
        workspaceId = WORKSPACE,
        accountId = ACCOUNT,
        recordedAt = RECORDED_AT,
    )

    val all: List<EventPayload> = listOf(
        operationCreated, operationRevised, operationCanceled,
        accountCreated, accountRevised,
        categoryCreated, categoryRevised,
        transferCreated, transferRevised, transferCanceled,
        anchorCreated, anchorCanceled,
    )
}

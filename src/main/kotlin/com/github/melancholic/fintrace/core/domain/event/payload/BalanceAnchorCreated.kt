package com.github.melancholic.fintrace.core.domain.event.payload

import com.github.melancholic.fintrace.core.domain.projection.BalanceAnchorProjection
import com.github.melancholic.fintrace.core.service.projection.ProjectionTarget
import java.math.BigDecimal
import java.time.Instant
import java.time.OffsetDateTime
import java.util.*

sealed interface BalanceAnchorCreated :
    BalanceAnchorEventPayload,
    CreateEventPayload,
    TemporalEventPayload {
    val value: BigDecimal
    val externalRef: String?

    override fun projections() = listOf(
        BalanceAnchorProjection(
            id = id,
            workspaceId = workspaceId,
            accountId = accountId,
            value = value,
            occurredAt = occurredAt,
            externalRef = externalRef,
            recordedAt = recordedAt
        )
    )

    override fun touchedIds(): Map<ProjectionTarget, Set<UUID>> = mapOf(ProjectionTarget.ACCOUNT to setOf(accountId))
}

/**
 * WARNING: Shouldn't be changed ever.
 * In case of any changes required, have to create a next version of entity.
 */
data class BalanceAnchorCreatedV1(
    override val id: UUID,
    override val workspaceId: UUID,
    override val accountId: UUID,
    override val value: BigDecimal,
    override val occurredAt: OffsetDateTime,
    override val recordedAt: Instant,
    override val externalRef: String?,
    override val version: Int = VERSION
) : BalanceAnchorCreated {

    companion object {
        const val TYPE = "balance_anchor.created.v1"
        const val VERSION = 1
    }
}

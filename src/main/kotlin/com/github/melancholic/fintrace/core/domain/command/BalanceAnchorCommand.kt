package com.github.melancholic.fintrace.core.domain.command

import com.github.melancholic.fintrace.core.domain.entity.BalanceAnchorContainer
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.*

sealed interface BalanceAnchorCommand<R> : Command<R> {
    val accountId: UUID
}

sealed interface ExistingBalanceAnchorCommand<R> : BalanceAnchorCommand<R> {
    val anchorId: UUID
}

data class CreateBalanceAnchorCommand(
    override val id: UUID? = null,
    override val externalRef: String? = null,
    override val workspaceId: UUID,
    override val accountId: UUID,
    val value: BigDecimal,
    override val occurredAt: OffsetDateTime
) : TemporalCommand<BalanceAnchorContainer>,
    BalanceAnchorCommand<BalanceAnchorContainer>,
    CreateCommand<BalanceAnchorContainer>

data class CancelBalanceAnchorCommand(
    override val workspaceId: UUID,
    override val accountId: UUID,
    override val anchorId: UUID
) : ExistingBalanceAnchorCommand<Unit>,
    CancelCommand<Unit>

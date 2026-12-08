package com.github.melancholic.fintrace.core.domain.projection

import java.time.LocalDateTime
import java.util.*

data class AccountProjection(
    override val id: UUID,
    override val workspaceId: UUID,
    val name: String,
    val currency: String,
    val archived: Boolean,
    val icon: String?,
    val externalRef: String?,
    override val recordedAt: LocalDateTime,
    override val touchedAt: LocalDateTime? = null
) : Projection,
    TouchableProjection

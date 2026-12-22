package com.github.melancholic.fintrace.core.domain.projection

import java.time.Instant
import java.util.*

data class AccountProjection(
    override val id: UUID,
    override val workspaceId: UUID,
    val name: String,
    val currency: String,
    val archived: Boolean,
    val icon: String?,
    val externalRef: String?,
    override val recordedAt: Instant,
    override val touchedAt: Instant? = null
) : Projection,
    TouchableProjection

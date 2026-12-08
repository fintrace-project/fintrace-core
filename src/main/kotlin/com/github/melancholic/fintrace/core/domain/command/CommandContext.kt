package com.github.melancholic.fintrace.core.domain.command

import com.github.melancholic.fintrace.core.domain.entity.ImporterDetails
import java.time.LocalDateTime
import java.util.*

data class CommandContext(
    val initiator: UUID,
    val recordedAt: LocalDateTime,
    val importer: ImporterDetails? = null,
    val importJobId: UUID? = null,
)

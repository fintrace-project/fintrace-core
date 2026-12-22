package com.github.melancholic.fintrace.core.util

import org.springframework.stereotype.Component
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Needed for testing proposals
 */
interface TimestampProvider {
    fun now(): Instant
    fun today(zone: ZoneId = ZoneId.systemDefault()): LocalDate
}

@Component
class TimestampProviderImpl : TimestampProvider {

    override fun now(): Instant = Instant.now().truncatedTo(ChronoUnit.MICROS)

    override fun today(zone: ZoneId): LocalDate = LocalDate.ofInstant(now(), zone)
}

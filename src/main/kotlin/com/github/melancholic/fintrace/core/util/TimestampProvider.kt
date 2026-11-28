package com.github.melancholic.fintrace.core.util

import org.springframework.stereotype.Component
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/**
 * Needed for testing proposals
 */
interface TimestampProvider {
    fun now(): LocalDateTime
    fun today(): LocalDate
}

@Component
class TimestampProviderImpl : TimestampProvider {

    override fun now(): LocalDateTime = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS)

    override fun today(): LocalDate = now().toLocalDate()

}
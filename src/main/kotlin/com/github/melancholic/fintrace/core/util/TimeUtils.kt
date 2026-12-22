package com.github.melancholic.fintrace.core.util

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId

fun Instant.atSystemOffset(): OffsetDateTime = atZone(ZoneId.systemDefault()).toOffsetDateTime()

package com.github.melancholic.fintrace.core

import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId

// Statistics still read a row's day in the server's zone, so a row meant for a given day sits at the server's offset
fun LocalDateTime.atServerOffset(): OffsetDateTime = atZone(ZoneId.systemDefault()).toOffsetDateTime()

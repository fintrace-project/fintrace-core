package com.github.melancholic.fintrace.core

import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId

// Statistics still read a row's day in the server's zone, so a row meant for a given day sits at the server's offset
fun LocalDateTime.atServerOffset(): OffsetDateTime = atZone(ZoneId.systemDefault()).toOffsetDateTime()

// For the same reason the caller's "today" is taken in the server's zone
val CALLER_ZONE: ZoneId = ZoneId.systemDefault()

fun getInCallerZone(url: String): MockHttpServletRequestBuilder = MockMvcRequestBuilders.get(url).param("timeZone", CALLER_ZONE.id)

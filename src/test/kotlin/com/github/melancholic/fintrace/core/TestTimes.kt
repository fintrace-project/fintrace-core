package com.github.melancholic.fintrace.core

import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId

// Every row counts on its own local day, so any offset would do; the server's keeps a test row's wall clock readable
fun LocalDateTime.atServerOffset(): OffsetDateTime = atZone(ZoneId.systemDefault()).toOffsetDateTime()

// The zone test rows are placed in, so a defaulted "today" is the day those rows are dated by
val CALLER_ZONE: ZoneId = ZoneId.systemDefault()

fun getInCallerZone(url: String): MockHttpServletRequestBuilder = MockMvcRequestBuilders.get(url).param("timeZone", CALLER_ZONE.id)

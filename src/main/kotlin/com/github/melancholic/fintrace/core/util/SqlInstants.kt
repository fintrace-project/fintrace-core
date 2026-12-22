package com.github.melancholic.fintrace.core.util

import java.sql.ResultSet
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset

// pgjdbc binds no Instant, and a Timestamp would be read in the JVM's zone: always through UTC
fun Instant?.toSqlParam(): OffsetDateTime? = this?.atOffset(ZoneOffset.UTC)

fun ResultSet.getInstant(column: String): Instant = getObject(column, OffsetDateTime::class.java).toInstant()

fun ResultSet.getInstantOrNull(column: String): Instant? = getObject(column, OffsetDateTime::class.java)?.toInstant()

fun ResultSet.getOffsetDateTime(column: String, offsetColumn: String): OffsetDateTime =
    getObject(column, OffsetDateTime::class.java).withOffsetSameInstant(ZoneOffset.ofTotalSeconds(getInt(offsetColumn)))

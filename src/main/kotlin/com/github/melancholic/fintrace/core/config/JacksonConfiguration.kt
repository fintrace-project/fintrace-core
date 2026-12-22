package com.github.melancholic.fintrace.core.config

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import tools.jackson.core.JsonParser
import tools.jackson.databind.DeserializationContext
import tools.jackson.databind.ValueDeserializer
import tools.jackson.databind.ext.javatime.deser.InstantDeserializer
import tools.jackson.databind.module.SimpleModule
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit

@Configuration
class JacksonConfiguration {

    @Bean
    fun microsecondTimestamps(): SimpleModule = SimpleModule("fintrace-microsecond-timestamps")
        .addDeserializer(OffsetDateTime::class.java, MicrosecondOffsetDateTimeDeserializer)

    private object MicrosecondOffsetDateTimeDeserializer : ValueDeserializer<OffsetDateTime>() {
        override fun deserialize(p: JsonParser, ctxt: DeserializationContext): OffsetDateTime =
            InstantDeserializer.OFFSET_DATE_TIME.deserialize(p, ctxt).truncatedTo(ChronoUnit.MICROS)
    }
}

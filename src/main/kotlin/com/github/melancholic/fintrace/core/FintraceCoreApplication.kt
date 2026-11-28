package com.github.melancholic.fintrace.core

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication
import org.springframework.scheduling.annotation.EnableAsync
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity

@SpringBootApplication
@EnableWebSecurity
@EnableScheduling
@EnableAsync
@ConfigurationPropertiesScan("com.github.melancholic.fintrace.core.config")
class FintraceCoreApplication

fun main(args: Array<String>) {
    runApplication<FintraceCoreApplication>(*args)
}

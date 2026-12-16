package com.github.melancholic.fintrace.core.config

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "fintrace.icons")
data class IconsProperties(
    val names: List<String>
)

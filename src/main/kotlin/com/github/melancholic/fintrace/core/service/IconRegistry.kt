package com.github.melancholic.fintrace.core.service

import com.github.melancholic.fintrace.core.config.IconsProperties
import com.github.melancholic.fintrace.core.validation.ValidationConstants.MAX_ICON_LENGTH
import org.springframework.stereotype.Component

sealed interface IconRegistry {
    fun getRegisteredIconNames(): Set<String>
    fun contains(name: String): Boolean
}

@Component
class DefaultIconRegistry(
    iconsProperties: IconsProperties,
) : IconRegistry {
    init {
        val invalidNames = iconsProperties.names
            .filter { it.length > MAX_ICON_LENGTH }
            .toSet()

        require(invalidNames.isEmpty()) { "Icon names $invalidNames are invalid" }
    }

    private val names = iconsProperties.names
        .sorted()
        .toSet()

    override fun getRegisteredIconNames(): Set<String> = names

    override fun contains(name: String) = names.contains(name)
}

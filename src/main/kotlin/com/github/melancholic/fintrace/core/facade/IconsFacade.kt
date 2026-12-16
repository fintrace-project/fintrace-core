package com.github.melancholic.fintrace.core.facade

import com.github.melancholic.fintrace.core.aop.LoggedAsRead
import com.github.melancholic.fintrace.core.service.IconRegistry
import org.springframework.stereotype.Service

sealed interface IconsFacade : RestFacade {
    fun getRegisteredIcons(): Set<String>
}

@Service
class IconsFacadeImpl(
    private val iconsRegistry: IconRegistry,
) : IconsFacade {

    @LoggedAsRead
    override fun getRegisteredIcons(): Set<String> = iconsRegistry.getRegisteredIconNames()
}

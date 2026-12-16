package com.github.melancholic.fintrace.core.api.v1.controller

import com.github.melancholic.fintrace.core.TestcontainersConfiguration
import com.github.melancholic.fintrace.core.security.RealmRoleConverter
import com.github.melancholic.fintrace.core.service.IconRegistry
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.util.*

@Import(TestcontainersConfiguration::class)
@SpringBootTest
@AutoConfigureMockMvc
class IconsRestControllerTest(
    @Autowired private val mvc: MockMvc,
    @Autowired private val registry: IconRegistry,
) {

    @Test
    fun `the icon names are listed in the registry's order`() {
        mvc.perform(get(ICONS).with(token()))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.items[*].name").value(registry.getRegisteredIconNames().toList()))
    }

    private fun token() = jwt()
        .jwt { jwt ->
            jwt.subject(UUID.randomUUID().toString())
                .claim("realm_access", mapOf("roles" to listOf("fintrace:user")))
        }
        .authorities(RealmRoleConverter())

    private companion object {
        const val ICONS = "/api/v1/icons"
    }
}

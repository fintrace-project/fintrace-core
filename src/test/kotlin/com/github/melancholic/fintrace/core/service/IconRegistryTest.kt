package com.github.melancholic.fintrace.core.service

import com.github.melancholic.fintrace.core.TestcontainersConfiguration
import com.github.melancholic.fintrace.core.config.DefaultIcons
import com.github.melancholic.fintrace.core.config.IconsProperties
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@Import(TestcontainersConfiguration::class)
@SpringBootTest
class IconRegistryTest(
    @Autowired private val registry: IconRegistry,
    @Autowired private val properties: IconsProperties,
) {

    private val names get() = registry.getRegisteredIconNames()

    @Test
    fun `icons yml names no icon twice`() {
        // Read before the registry's set, which would collapse a repeat
        val repeated = properties.names.groupingBy { it }.eachCount().filterValues { it > 1 }.keys

        assertEquals(emptySet(), repeated)
    }

    @Test
    fun `the registry holds the file's names in name order`() {
        assertEquals(properties.names.sorted(), names.toList())
    }

    @Test
    fun `every name is icon, group and name, at most 60 characters`() {
        val pattern = Regex("""icon\.[a-z]+\.[a-z][a-z0-9]*(-[a-z0-9]+)*""")

        val malformed = names.filterNot { pattern.matches(it) && it.length <= 60 }

        assertEquals(emptyList(), malformed)
    }

    @Test
    fun `the seeded system categories' icons are registered`() {
        val seeded = listOf(DefaultIcons.ICON_INCOME, DefaultIcons.ICON_EXPENSE, DefaultIcons.ICON_OTHERS)

        assertTrue(names.containsAll(seeded), "missing: ${seeded - names}")
    }
}

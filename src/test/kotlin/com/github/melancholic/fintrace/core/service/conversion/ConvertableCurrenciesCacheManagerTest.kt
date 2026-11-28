package com.github.melancholic.fintrace.core.service.conversion

import org.junit.jupiter.api.Test
import java.time.LocalDate
import kotlin.test.assertEquals

class ConvertableCurrenciesCacheManagerTest {

    private val manager = currenciesCacheManager()

    @Test
    fun `replace drops currencies no longer listed and keeps the listed ones`() {
        manager.replace(mapOf("RSD" to currency("RSD"), "USD" to currency("USD")))

        manager.replace(mapOf("USD" to currency("USD"), "GEL" to currency("GEL")))

        assertEquals(setOf("USD", "GEL"), manager.cache().asMap().keys)
    }

    @Test
    fun `replace updates a listed currency`() {
        manager.replace(mapOf("RSD" to currency("RSD")))
        val newer = currency("RSD", LocalDate.of(2026, 11, 28))

        manager.replace(mapOf("RSD" to newer))

        assertEquals(newer, manager.cache().getIfPresent("RSD"))
    }

    @Test
    fun `convertable keeps only the listed currencies`() {
        manager.replace(mapOf("RSD" to currency("RSD"), "USD" to currency("USD")))

        assertEquals(setOf("RSD"), manager.convertable(setOf("RSD", "XAF")))
    }

    @Test
    fun `convertable with no list yet filters nothing`() {
        assertEquals(setOf("RSD", "XAF"), manager.convertable(setOf("RSD", "XAF")))
    }

    @Test
    fun `convertable of only unlisted currencies is empty`() {
        manager.replace(mapOf("USD" to currency("USD")))

        assertEquals(emptySet(), manager.convertable(setOf("XAF", "BOV")))
    }

    private fun currency(code: String, endDate: LocalDate = LocalDate.of(2026, 11, 27)) =
        ConvertableCurrency(code, code, LocalDate.of(2000, 1, 3), endDate)
}

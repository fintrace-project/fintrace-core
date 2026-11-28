package com.github.melancholic.fintrace.core.validation

import com.github.melancholic.fintrace.core.exception.UnknownCurrencyCodeException
import com.github.melancholic.fintrace.core.exception.ValidationError
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow
import org.junit.jupiter.api.assertThrows
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class CurrencyValidatorTest {

    @Test
    fun `a current currency passes`() {
        listOf("EUR", "USD", "RSD", "AMD", "RUB").forEach {
            assertDoesNotThrow { CurrencyValidator.requireKnown(it, "currency") }
        }
    }

    @Test
    fun `a withdrawn or unconvertible but real currency passes`() {
        listOf("BYR", "HRK", "DEM", "CHE", "XAU").forEach {
            assertDoesNotThrow { CurrencyValidator.requireKnown(it, "currency") }
        }
    }

    @Test
    fun `the codes that are never money are refused, naming the field`() {
        listOf("XXX", "XTS").forEach {
            val e = assertThrows<UnknownCurrencyCodeException> { CurrencyValidator.requireKnown(it, "defaultCurrency") }
            assertEquals("Unknown currency code '$it'", e.message)
            assertEquals("defaultCurrency", e.field)
        }
    }

    @Test
    fun `a well-shaped code no currency has is unknown`() {
        val e = assertThrows<UnknownCurrencyCodeException> { CurrencyValidator.requireKnown("ZZZ", "currency") }
        assertEquals("currency", e.field)
    }

    @Test
    fun `a code of the wrong shape is a validation error, not an unknown code`() {
        listOf("eur", "EU", "EURO", "E1R", "").forEach {
            val e = assertThrows<ValidationError> { CurrencyValidator.requireKnown(it, "currency") }
            assertFalse(e is UnknownCurrencyCodeException, it)
            assertEquals("currency", e.field)
        }
    }
}

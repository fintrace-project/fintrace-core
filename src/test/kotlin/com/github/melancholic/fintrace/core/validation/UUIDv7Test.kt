package com.github.melancholic.fintrace.core.validation

import com.github.melancholic.fintrace.core.util.UUIDv7Generator
import jakarta.validation.Validation
import org.junit.jupiter.api.Test
import java.util.UUID
import kotlin.test.assertEquals

class UUIDv7Test {

    private data class Request(
        @UUIDv7
        val id: UUID?
    )

    private val validator = Validation.buildDefaultValidatorFactory().validator

    @Test
    fun `an id left out passes`() {
        assertEquals(emptyList(), refusedFields(null))
    }

    @Test
    fun `an id Core would generate itself passes`() {
        assertEquals(emptyList(), refusedFields(UUIDv7Generator().nextUUID()))
    }

    @Test
    fun `an id of another version is refused, naming the field`() {
        assertEquals(listOf("id"), refusedFields(UUID.randomUUID()))
        assertEquals(listOf("id"), refusedFields(UUID(0, 0)))
    }

    private fun refusedFields(id: UUID?): List<String> = validator.validate(Request(id)).map { it.propertyPath.toString() }
}

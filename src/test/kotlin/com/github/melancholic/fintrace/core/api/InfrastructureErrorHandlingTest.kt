package com.github.melancholic.fintrace.core.api

import com.github.melancholic.fintrace.core.exception.CoreErrorCode
import com.github.melancholic.fintrace.core.exception.FrankfurterUnavailableException
import com.github.melancholic.fintrace.core.exception.UnknownCurrencyCodeException
import org.junit.jupiter.api.Test
import org.springframework.http.HttpStatus
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class InfrastructureErrorHandlingTest {

    private val handler = CoreRestControllerErrorHandler()

    @Test
    fun `the rate provider unavailable is 503`() {
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, statusOf(FrankfurterUnavailableException()))
    }

    @Test
    fun `an unknown currency is 400`() {
        assertEquals(HttpStatus.BAD_REQUEST, statusOf(UnknownCurrencyCodeException("XXX", "currency")))
    }

    @Test
    fun `the 503 names its code and hides the detail`() {
        val e = FrankfurterUnavailableException(IOException("Connection refused"))

        val problem = handler.handleCoreException(e)

        assertEquals(503, problem.status)
        assertEquals(CoreErrorCode.CONVERSION_CURRENCY_PROVIDER_NOT_AVAILABLE, problem.properties?.get("code"))
        assertNotEquals(e.message, problem.detail)
    }

    @Test
    fun `an unknown currency names its field`() {
        val problem = handler.handleCoreException(UnknownCurrencyCodeException("XXX", "currency"))

        assertEquals(400, problem.status)
        assertEquals("Unknown currency code 'XXX'", problem.detail)
        assertEquals(
            listOf(mapOf("field" to "currency", "message" to "Unknown currency code 'XXX'")),
            problem.properties?.get("errors"),
        )
    }
}

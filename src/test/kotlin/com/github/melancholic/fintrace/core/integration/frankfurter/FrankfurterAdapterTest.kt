package com.github.melancholic.fintrace.core.integration.frankfurter

import com.github.melancholic.fintrace.core.exception.ApplicationException
import com.github.melancholic.fintrace.core.exception.FrankfurterUnavailableException
import com.github.melancholic.fintrace.core.service.conversion.ConvertableCurrency
import com.github.melancholic.fintrace.core.service.conversion.ExchangeRate
import com.github.melancholic.fintrace.core.service.conversion.currenciesCacheManager
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.http.HttpStatus
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.HttpServerErrorException
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClientException
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class FrankfurterAdapterTest {

    private val client = RecordingClient()
    private val known = currenciesCacheManager().apply {
        replace(listOf("RSD", "USD").associateWith { ConvertableCurrency(it, it, FROM, TO) })
    }
    private val adapter = FrankfurterAdapterImpl(client, known)

    @Test
    fun `a currency the provider does not list is not asked for`() {
        adapter.getExchangeRates("EUR", linkedSetOf("RSD", "XAF", "USD"), FROM, TO)

        assertEquals("RSD,USD", client.calls.single().quotes)
    }

    @Test
    fun `with no currency list loaded every currency is asked for`() {
        val adapter = FrankfurterAdapterImpl(client, currenciesCacheManager())

        adapter.getExchangeRates("EUR", linkedSetOf("RSD", "XAF"), FROM, TO)

        assertEquals("RSD,XAF", client.calls.single().quotes)
    }

    @Test
    fun `only unlisted currencies mean no request and no rates`() {
        val rates = adapter.getExchangeRates("EUR", setOf("XAF", "BOV"), FROM, TO)

        assertTrue(client.calls.isEmpty())
        assertTrue(rates.rates.isEmpty())
    }

    @Test
    fun `the currencies go as one comma-separated quotes value`() {
        adapter.getExchangeRates("EUR", linkedSetOf("RSD", "USD"), FROM, TO)

        assertEquals(Call("EUR", "RSD,USD", FROM, TO), client.calls.single())
    }

    @Test
    fun `each row becomes a rate named by its quote`() {
        client.answer = listOf(
            FrankfurterExchangeRateResponse(TO, "EUR", "USD", BigDecimal("1.0969")),
            FrankfurterExchangeRateResponse(TO, "EUR", "RSD", BigDecimal("117.15")),
        )

        val rates = adapter.getExchangeRates("EUR", setOf("USD", "RSD"), FROM, TO)

        assertEquals("EUR", rates.baseCurrency)
        assertEquals(FROM, rates.from)
        assertEquals(TO, rates.to)
        assertEquals(
            listOf(ExchangeRate("USD", TO, BigDecimal("1.0969")), ExchangeRate("RSD", TO, BigDecimal("117.15"))),
            rates.rates,
        )
    }

    @Test
    fun `rates outside the requested span are never returned`() {
        val from = LocalDate.of(2026, 1, 1)
        val to = LocalDate.of(2026, 1, 2)
        client.answer = listOf(
            FrankfurterExchangeRateResponse(LocalDate.of(2025, 12, 31), "EUR", "USD", BigDecimal("1.1762")),
            FrankfurterExchangeRateResponse(to, "EUR", "USD", BigDecimal("1.1745")),
            FrankfurterExchangeRateResponse(to.plusDays(1), "EUR", "USD", BigDecimal("1.1730")),
        )

        val rates = adapter.getExchangeRates("EUR", setOf("USD"), from, to)

        assertEquals(listOf(ExchangeRate("USD", to, BigDecimal("1.1745"))), rates.rates)
    }

    @Test
    fun `a 5xx is the provider unavailable`() {
        val cause = HttpServerErrorException(HttpStatus.SERVICE_UNAVAILABLE)
        client.failure = cause

        val e = assertThrows<FrankfurterUnavailableException> { adapter.getExchangeRates("EUR", setOf("USD"), FROM, TO) }

        assertSame(cause, e.cause)
    }

    @Test
    fun `a timeout or refused connection is the provider unavailable`() {
        client.failure = ResourceAccessException("Connection refused")

        assertThrows<FrankfurterUnavailableException> { adapter.getExchangeRates("EUR", setOf("USD"), FROM, TO) }
    }

    @Test
    fun `a 4xx is our own mistake, not an outage`() {
        client.failure = HttpClientErrorException(HttpStatus.UNPROCESSABLE_CONTENT)

        assertThrows<ApplicationException> { adapter.getExchangeRates("EUR", setOf("USD"), FROM, TO) }
    }

    @Test
    fun `an unreadable answer is our own mistake, not an outage`() {
        client.failure = RestClientException("Could not extract response")

        assertThrows<ApplicationException> { adapter.getExchangeRates("EUR", setOf("USD"), FROM, TO) }
    }

    @Test
    fun `each listed currency becomes a convertable currency`() {
        client.currencies = listOf(
            FrankfurterCurrencyResponse("RSD", "Serbian Dinar", LocalDate.of(2000, 1, 3), TO),
            FrankfurterCurrencyResponse("USD", "United States Dollar", FROM, TO),
        )

        assertEquals(
            setOf(
                ConvertableCurrency("RSD", "Serbian Dinar", LocalDate.of(2000, 1, 3), TO),
                ConvertableCurrency("USD", "United States Dollar", FROM, TO),
            ),
            adapter.getConvertableCurrencies(),
        )
    }

    @Test
    fun `the currency list unreachable is the provider unavailable`() {
        client.failure = ResourceAccessException("Connection refused")

        assertThrows<FrankfurterUnavailableException> { adapter.getConvertableCurrencies() }
    }

    @Test
    fun `the currency list refused is our own mistake`() {
        client.failure = HttpClientErrorException(HttpStatus.NOT_FOUND)

        assertThrows<ApplicationException> { adapter.getConvertableCurrencies() }
    }

    private data class Call(
        val base: String,
        val quotes: String,
        val from: LocalDate,
        val to: LocalDate?
    )

    private class RecordingClient : FrankfurterRestClient {
        val calls = mutableListOf<Call>()
        var answer: List<FrankfurterExchangeRateResponse> = emptyList()
        var currencies: List<FrankfurterCurrencyResponse> = emptyList()
        var failure: RuntimeException? = null

        override fun getSupportedCurrencies(): List<FrankfurterCurrencyResponse> {
            failure?.let { throw it }
            return currencies
        }

        override fun getExchangeRates(
            baseCurrency: String,
            currencies: String,
            from: LocalDate,
            to: LocalDate?
        ): List<FrankfurterExchangeRateResponse> {
            calls += Call(baseCurrency, currencies, from, to)
            failure?.let { throw it }
            return answer
        }
    }

    private companion object {
        val FROM: LocalDate = LocalDate.of(2000, 1, 1)
        val TO: LocalDate = LocalDate.of(2026, 11, 27)
    }
}

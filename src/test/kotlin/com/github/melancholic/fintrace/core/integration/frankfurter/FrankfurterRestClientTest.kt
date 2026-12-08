package com.github.melancholic.fintrace.core.integration.frankfurter

import org.junit.jupiter.api.Test
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestClient
import org.springframework.web.client.support.RestClientAdapter
import org.springframework.web.service.invoker.HttpServiceProxyFactory
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.assertEquals

class FrankfurterRestClientTest {

    private val builder = RestClient.builder().baseUrl("http://frankfurter.test")
    private val server = MockRestServiceServer.bindTo(builder).build()
    private val client = HttpServiceProxyFactory.builderFor(RestClientAdapter.create(builder.build())).build()
        .createClient(FrankfurterRestClient::class.java)

    @Test
    fun `dates go as ISO dates and the quotes as one value`() {
        server.expect(requestTo("http://frankfurter.test/v2/rates?base=EUR&quotes=RSD%2CUSD&from=2000-01-01&to=2026-11-27"))
            .andExpect(method(HttpMethod.GET))
            .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON))

        client.getExchangeRates("EUR", "RSD,USD", LocalDate.of(2000, 1, 1), LocalDate.of(2026, 11, 27))

        server.verify()
    }

    @Test
    fun `without an end date no to parameter is sent`() {
        server.expect(requestTo("http://frankfurter.test/v2/rates?base=EUR&quotes=USD&from=2026-11-27"))
            .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON))

        client.getExchangeRates("EUR", "USD", LocalDate.of(2026, 11, 27))

        server.verify()
    }

    @Test
    fun `the currency list maps snake case fields and ignores the rest`() {
        server.expect(requestTo("http://frankfurter.test/v2/currencies"))
            .andRespond(
                withSuccess(
                    """[{"iso_code":"AED","iso_numeric":"784","name":"United Arab Emirates Dirham","symbol":"x",""" +
                        """"start_date":"1997-11-02","end_date":"2026-11-23"}]""",
                    MediaType.APPLICATION_JSON,
                )
            )

        assertEquals(
            listOf(
                FrankfurterCurrencyResponse(
                    "AED",
                    "United Arab Emirates Dirham",
                    LocalDate.of(1997, 11, 2),
                    LocalDate.of(2026, 11, 23)
                )
            ),
            client.getSupportedCurrencies(),
        )
    }

    @Test
    fun `the answer maps to rows, rates exact and unknown fields ignored`() {
        server.expect(requestTo("http://frankfurter.test/v2/rates?base=EUR&quotes=USD&from=2026-11-27"))
            .andRespond(
                withSuccess(
                    """[{"date":"2026-11-27","base":"EUR","quote":"USD","rate":1.0969,"providers":["ECB"]}]""",
                    MediaType.APPLICATION_JSON,
                )
            )

        val rows = client.getExchangeRates("EUR", "USD", LocalDate.of(2026, 11, 27))

        assertEquals(
            listOf(FrankfurterExchangeRateResponse(LocalDate.of(2026, 11, 27), "EUR", "USD", BigDecimal("1.0969"))),
            rows,
        )
    }
}

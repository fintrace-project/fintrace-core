package com.github.melancholic.fintrace.core.integration

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.content
import org.springframework.test.web.client.match.MockRestRequestMatchers.header
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.HttpServerErrorException
import org.springframework.web.client.RestClient
import kotlin.test.assertEquals

class CallLoggingInterceptorTest {

    private val logger = LoggerFactory.getLogger(CallLoggingInterceptor::class.java) as Logger
    private val previousLevel = logger.level

    private val builder = RestClient.builder()
        .baseUrl("http://provider.test")
        .requestInterceptor(CallLoggingInterceptor("provider"))
    private val server = MockRestServiceServer.bindTo(builder).build()
    private val client = builder.build()

    @AfterEach
    fun restoreLevel() {
        logger.level = previousLevel
    }

    @Test
    fun `at INFO the caller gets the whole body`() {
        logger.level = Level.INFO
        server.expect(requestTo("http://provider.test/v2/rates")).andRespond(withSuccess(BODY, MediaType.APPLICATION_JSON))

        assertEquals(BODY, client.get().uri("/v2/rates").retrieve().body(String::class.java))
    }

    @Test
    fun `at DEBUG the caller still gets the whole body`() {
        logger.level = Level.DEBUG
        server.expect(requestTo("http://provider.test/v2/rates")).andRespond(withSuccess(BODY, MediaType.APPLICATION_JSON))

        assertEquals(BODY, client.get().uri("/v2/rates").retrieve().body(String::class.java))
    }

    @Test
    fun `at DEBUG the request goes out unchanged`() {
        logger.level = Level.DEBUG
        server.expect(requestTo("http://provider.test/token"))
            .andExpect(header("Authorization", "Bearer abc"))
            .andExpect(content().string("grant_type=x&client_secret=hush"))
            .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON))

        client.post().uri("/token")
            .header("Authorization", "Bearer abc")
            .contentType(MediaType.APPLICATION_FORM_URLENCODED)
            .body("grant_type=x&client_secret=hush")
            .retrieve().body(String::class.java)

        server.verify()
    }

    @Test
    fun `an error status still reaches the caller`() {
        logger.level = Level.DEBUG
        server.expect(requestTo("http://provider.test/v2/rates")).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE))

        assertThrows<HttpServerErrorException> { client.get().uri("/v2/rates").retrieve().body(String::class.java) }
    }

    private companion object {
        const val BODY = """[{"date":"2026-11-27","base":"EUR","quote":"USD","rate":1.0969}]"""
    }
}

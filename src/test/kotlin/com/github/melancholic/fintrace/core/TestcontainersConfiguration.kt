package com.github.melancholic.fintrace.core

import com.github.melancholic.fintrace.core.service.conversion.ConvertableCurrenciesProvider
import com.github.melancholic.fintrace.core.service.conversion.ExchangeRatesProvider
import com.github.melancholic.fintrace.core.service.conversion.FakeCurrenciesProvider
import com.github.melancholic.fintrace.core.service.conversion.FakeRatesProvider
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import org.springframework.security.oauth2.jwt.BadJwtException
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName

@TestConfiguration(proxyBeanMethods = false)
class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    fun postgresContainer(): PostgreSQLContainer {
        // Must track fintrace-infra's docker-compose.yml — testing against a different major is how
        // a version-specific defect reaches the NAS unnoticed.
        return PostgreSQLContainer(DockerImageName.parse("postgres:18"))
    }

    /**
     * A decoder, so the application starts without an issuer: the resource server requires one, and
     * only a deployment has a Keycloak. Tests put the caller in place directly — MockMvc's `user()`
     * and `jwt()` — so no token is ever decoded here. A dynamic property cannot replace this: Boot
     * evaluates its auto-configuration conditions before a `DynamicPropertyRegistrar` runs, so the
     * issuer would still look absent and no decoder would be created at all.
     *
     * Given an issuer (a `bootTestRun` against Keycloak), the condition no longer matches and Boot's
     * real decoder validates real tokens. `application.yml` maps `FINTRACE_OAUTH2_ISSUER_URI` with an
     * empty default, so "no issuer" means an empty property here, not a missing one.
     */
    @Bean
    @ConditionalOnExpression("'\${spring.security.oauth2.resourceserver.jwt.issuer-uri:}' == ''")
    fun jwtDecoder(): JwtDecoder = JwtDecoder { throw BadJwtException("Tests carry no real tokens") }

    // No test reaches Frankfurter: these replace the adapter for every booted context.
    @Bean
    @Primary
    fun testRatesProvider(): ExchangeRatesProvider = FakeRatesProvider(TestRates.RATES)

    @Bean
    @Primary
    fun testCurrenciesProvider(): ConvertableCurrenciesProvider = FakeCurrenciesProvider(TestRates.CURRENCIES)
}

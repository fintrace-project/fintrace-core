package com.github.melancholic.fintrace.core.config

import com.github.melancholic.fintrace.core.integration.CallLoggingInterceptor
import com.github.melancholic.fintrace.core.integration.frankfurter.FrankfurterRestClient
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.resilience.annotation.EnableResilientMethods
import org.springframework.web.client.support.RestClientHttpServiceGroupConfigurer
import org.springframework.web.service.registry.ImportHttpServices


@Configuration
@EnableResilientMethods
@ImportHttpServices(group = RestClientConfiguration.FRANKFURTER_GROUP, types = [FrankfurterRestClient::class])
class RestClientConfiguration {

    @Bean
    fun frankfurterCallLogging() = RestClientHttpServiceGroupConfigurer { groups ->
        groups.filterByName(FRANKFURTER_GROUP).forEachClient { _, builder ->
            builder.requestInterceptor(CallLoggingInterceptor(FRANKFURTER_GROUP))
        }
    }

    companion object {
        const val FRANKFURTER_GROUP = "fintrace-frankfurter"
    }
}

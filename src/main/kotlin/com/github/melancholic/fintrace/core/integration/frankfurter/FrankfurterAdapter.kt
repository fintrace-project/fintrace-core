package com.github.melancholic.fintrace.core.integration.frankfurter

import com.github.melancholic.fintrace.core.exception.ApplicationException
import com.github.melancholic.fintrace.core.exception.FrankfurterUnavailableException
import com.github.melancholic.fintrace.core.service.conversion.*
import org.springframework.resilience.annotation.Retryable
import org.springframework.stereotype.Component
import org.springframework.web.client.HttpServerErrorException
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.client.RestClientException
import java.time.LocalDate

interface FrankfurterAdapter :
    ExchangeRatesProvider,
    ConvertableCurrenciesProvider

@Component
@Retryable(includes = [FrankfurterUnavailableException::class], maxRetries = 2, delay = 500, multiplier = 2.0)
class FrankfurterAdapterImpl(
    private val frankfurterRestClient: FrankfurterRestClient,
    private val convertableCurrenciesCacheManager: ConvertableCurrenciesCacheManager
) : FrankfurterAdapter {

    override fun getExchangeRates(
        baseCurrency: String,
        currencies: Set<String>,
        from: LocalDate,
        to: LocalDate
    ): ExchangeRates {
        val convertableCurrencies = convertableCurrenciesCacheManager.convertable(currencies)

        val response = if (convertableCurrencies.isNotEmpty()) {
            doCall {
                frankfurterRestClient.getExchangeRates(
                    baseCurrency,
                    convertableCurrencies.joinToString(","),
                    from,
                    to
                )
            }
        } else {
            emptyList()
        }

        // Frankfurter API may return a date with business day BEFORE `from`.
        // We should exclude all rates out of `from .. to` to normalize our cache.
        val rates = response.filter { it.date in from..to }
            .map { ExchangeRate(it.quote, it.date, it.rate) }

        return ExchangeRates(
            baseCurrency = baseCurrency,
            from = from,
            to = to,
            rates = rates
        )
    }

    override fun getConvertableCurrencies(): Set<ConvertableCurrency> {
        val response = doCall { frankfurterRestClient.getSupportedCurrencies() }
        return response.map {
            ConvertableCurrency(
                code = it.isoCode,
                name = it.name,
                startDate = it.startDate,
                endDate = it.endDate
            )
        }.toSet()
    }

    private fun <T> doCall(func: () -> T): T = try {
        func()
    } catch (e: HttpServerErrorException) {
        throw FrankfurterUnavailableException(e)
    } catch (e: ResourceAccessException) {
        throw FrankfurterUnavailableException(e)
    } catch (e: RestClientException) {
        throw ApplicationException("fintrace-frankfurter refused the request: ${e.message}", e)
    }
}

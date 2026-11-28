package com.github.melancholic.fintrace.core.integration.frankfurter

import org.springframework.format.annotation.DateTimeFormat
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.service.annotation.GetExchange
import org.springframework.web.service.annotation.HttpExchange
import java.time.LocalDate


@HttpExchange("/")
interface FrankfurterRestClient {

    @GetExchange("v2/rates")
    fun getExchangeRates(
        @RequestParam("base") baseCurrency: String,
        @RequestParam("quotes") currencies: String,
        @RequestParam("from") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate,
        @RequestParam("to", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate? = null,
    ): List<FrankfurterExchangeRateResponse>

    @GetExchange("v2/currencies")
    fun getSupportedCurrencies(): List<FrankfurterCurrencyResponse>
}
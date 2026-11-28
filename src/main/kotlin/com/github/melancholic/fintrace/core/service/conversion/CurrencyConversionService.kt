package com.github.melancholic.fintrace.core.service.conversion

import com.github.melancholic.fintrace.core.util.TimestampProvider
import org.springframework.stereotype.Service
import java.math.BigDecimal
import java.time.LocalDate

interface CurrencyConversionService {
    fun convertCurrency(from: String, to: String, amount: BigDecimal): BigDecimal?
    fun convertCurrency(from: String, to: String, amount: BigDecimal, date: LocalDate): BigDecimal?
}

@Service
class CurrencyConversionServiceImpl(
    private val timestampProvider: TimestampProvider,
    private val exchangeRatesStore: ExchangeRatesStore
) : CurrencyConversionService {

    override fun convertCurrency(
        from: String,
        to: String,
        amount: BigDecimal
    ): BigDecimal? = convertCurrency(from, to, amount, timestampProvider.today())

    override fun convertCurrency(
        from: String,
        to: String,
        amount: BigDecimal,
        date: LocalDate
    ): BigDecimal? {
        if (from == to) return amount
        return exchangeRatesStore.getExchangeRate(from, to, date)?.let { amount.multiply(it.value) }
    }

}

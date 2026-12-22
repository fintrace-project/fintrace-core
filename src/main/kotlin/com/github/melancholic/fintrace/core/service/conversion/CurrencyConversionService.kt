package com.github.melancholic.fintrace.core.service.conversion

import com.github.melancholic.fintrace.core.domain.statistic.ConvertibleAmount
import com.github.melancholic.fintrace.core.domain.statistic.CurrencyAmount
import com.github.melancholic.fintrace.core.util.TimestampProvider
import org.springframework.stereotype.Service
import java.math.BigDecimal
import java.time.LocalDate

interface CurrencyConversionService {
    fun convertCurrency(
        from: String,
        to: String,
        amount: BigDecimal
    ): BigDecimal?
    fun convertCurrency(
        from: String,
        to: String,
        amount: BigDecimal,
        date: LocalDate
    ): BigDecimal?

    fun convertTo(
        amount: CurrencyAmount,
        targetCurrency: String,
        date: LocalDate
    ): ConvertibleAmount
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
    ): BigDecimal? = convertCurrency(from, to, amount, timestampProvider.today(RATES_ZONE))

    override fun convertCurrency(
        from: String,
        to: String,
        amount: BigDecimal,
        date: LocalDate
    ): BigDecimal? {
        if (from == to) return amount
        return exchangeRatesStore.getExchangeRate(from, to, date)?.let { amount.multiply(it.value) }
    }

    override fun convertTo(
        amount: CurrencyAmount,
        targetCurrency: String,
        date: LocalDate
    ): ConvertibleAmount {
        val rate = exchangeRatesStore.getExchangeRate(amount.currency, targetCurrency, date)
        return ConvertibleAmount(
            currency = amount.currency,
            total = amount.total,
            converted = rate?.let { amount.total.multiply(it.value) },
            rateDate = rate?.date
        )
    }
}

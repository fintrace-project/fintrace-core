package com.github.melancholic.fintrace.core

import com.github.melancholic.fintrace.core.service.conversion.ConvertableCurrency
import com.github.melancholic.fintrace.core.service.conversion.rate
import java.time.LocalDate

/** The rates every booted context reads, EUR-based: USD on a Friday, RSD on the Tuesday after. GBP is unlisted. */
object TestRates {
    val USD_DATE: LocalDate = LocalDate.of(2026, 3, 27)
    val RSD_DATE: LocalDate = LocalDate.of(2026, 3, 31)

    internal val RATES = listOf(
        rate("USD", USD_DATE, "1.10"),
        rate("RSD", RSD_DATE, "117.00"),
    )

    val CURRENCIES = setOf(
        ConvertableCurrency("USD", "US Dollar", LocalDate.of(2000, 1, 1), RSD_DATE),
        ConvertableCurrency("RSD", "Serbian Dinar", LocalDate.of(2000, 1, 1), RSD_DATE),
    )
}

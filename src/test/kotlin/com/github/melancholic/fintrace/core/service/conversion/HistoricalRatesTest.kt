package com.github.melancholic.fintrace.core.service.conversion

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class HistoricalRatesTest {

    private val year = HistoricalRates.of(
        listOf(usd(JAN_9, "1.12"), usd(JAN_5, "1.10"), usd(JAN_6, "1.11"))
    )

    @Test
    fun `floor on a day with its own rate is that rate`() {
        assertEquals(Rate(BigDecimal("1.11"), JAN_6), year.floor(JAN_6))
    }

    @Test
    fun `floor between two days is the earlier one`() {
        assertEquals(Rate(BigDecimal("1.11"), JAN_6), year.floor(LocalDate.of(2026, 1, 8)))
    }

    @Test
    fun `floor after the last day is the last rate`() {
        assertEquals(Rate(BigDecimal("1.12"), JAN_9), year.floor(LocalDate.of(2026, 12, 31)))
    }

    @Test
    fun `floor before the first day is nothing`() {
        assertNull(year.floor(LocalDate.of(2026, 1, 2)))
    }

    @Test
    fun `last and lastDate are the newest day whatever the input order`() {
        assertEquals(Rate(BigDecimal("1.12"), JAN_9), year.last())
        assertEquals(JAN_9, year.lastDate())
    }

    @Test
    fun `an empty year has no rate`() {
        assertNull(HistoricalRates.EMPTY.floor(JAN_6))
        assertNull(HistoricalRates.EMPTY.last())
        assertNull(HistoricalRates.EMPTY.lastDate())
    }

    @Test
    fun `of nothing is EMPTY`() {
        assertSame(HistoricalRates.EMPTY, HistoricalRates.of(emptyList()))
    }

    @Test
    fun `of refuses a duplicated date`() {
        assertThrows<IllegalArgumentException> { HistoricalRates.of(listOf(usd(JAN_5, "1.10"), usd(JAN_5, "1.11"))) }
    }

    @Test
    fun `of refuses several currencies`() {
        assertThrows<IllegalArgumentException> {
            HistoricalRates.of(listOf(usd(JAN_5, "1.10"), rate("RSD", JAN_6, "117.00")))
        }
    }

    @Test
    fun `of refuses several years`() {
        assertThrows<IllegalArgumentException> {
            HistoricalRates.of(listOf(usd(LocalDate.of(2025, 12, 31), "1.09"), usd(JAN_5, "1.10")))
        }
    }

    @Test
    fun `mergedWith lets the fresh rate win on the same day and appends new days`() {
        val merged = year.mergedWith(listOf(usd(JAN_6, "1.20"), usd(LocalDate.of(2026, 1, 12), "1.21")))

        assertEquals(Rate(BigDecimal("1.10"), JAN_5), merged.floor(JAN_5))
        assertEquals(Rate(BigDecimal("1.20"), JAN_6), merged.floor(JAN_6))
        assertEquals(Rate(BigDecimal("1.12"), JAN_9), merged.floor(JAN_9))
        assertEquals(LocalDate.of(2026, 1, 12), merged.lastDate())
    }

    @Test
    fun `mergedWith leaves the original untouched`() {
        year.mergedWith(listOf(usd(JAN_6, "1.20")))

        assertEquals(Rate(BigDecimal("1.11"), JAN_6), year.floor(JAN_6))
    }

    @Test
    fun `mergedWith nothing is the same instance`() {
        assertSame(year, year.mergedWith(emptyList()))
    }

    @Test
    fun `mergedWith another year is refused`() {
        assertThrows<IllegalArgumentException> { year.mergedWith(listOf(usd(LocalDate.of(2027, 1, 1), "1.30"))) }
    }

    private fun usd(date: LocalDate, value: String) = rate("USD", date, value)

    private companion object {
        val JAN_5: LocalDate = LocalDate.of(2026, 1, 5)
        val JAN_6: LocalDate = LocalDate.of(2026, 1, 6)
        val JAN_9: LocalDate = LocalDate.of(2026, 1, 9)
    }
}

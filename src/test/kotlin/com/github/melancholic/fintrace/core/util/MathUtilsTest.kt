package com.github.melancholic.fintrace.core.util

import com.github.melancholic.fintrace.core.util.MathUtils.divideWithDefaultPrecision
import com.github.melancholic.fintrace.core.util.MathUtils.roundToMinorUnits
import com.github.melancholic.fintrace.core.util.MathUtils.sharesOf
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MathUtilsTest {

    @Test
    fun `a division keeps four places, half even`() {
        assertEquals("0.3333", BigDecimal("1").divideWithDefaultPrecision(BigDecimal("3")).toPlainString())
        assertEquals("0.1234", BigDecimal("0.12345").divideWithDefaultPrecision(BigDecimal.ONE).toPlainString())
        assertEquals("0.1236", BigDecimal("0.12355").divideWithDefaultPrecision(BigDecimal.ONE).toPlainString())
    }

    @Test
    fun `an amount rounds half even to its currency's minor units`() {
        assertEquals("100.00", roundToMinorUnits(BigDecimal("100.005"), "EUR").toPlainString())
        assertEquals("100.02", roundToMinorUnits(BigDecimal("100.015"), "EUR").toPlainString())
        assertEquals("1634", roundToMinorUnits(BigDecimal("1634.5"), "JPY").toPlainString())
        assertEquals("1.234", roundToMinorUnits(BigDecimal("1.2345"), "BHD").toPlainString())
    }

    @Test
    fun `a currency without ISO minor units keeps four places`() {
        assertEquals("0.4167", roundToMinorUnits(BigDecimal("0.4166666"), "XAU").toPlainString())
    }

    @Test
    fun `rounding widens a short amount to the minor units`() {
        assertEquals("5.00", roundToMinorUnits(BigDecimal("5"), "USD").toPlainString())
    }

    @Test
    fun `shares of an even split are exact`() {
        assertEquals(listOf("0.7500", "0.2500"), shares("75", "25"))
    }

    @Test
    fun `the units left over go to the largest remainders`() {
        // 1/6, 2/6, 3/6 floor to 0.1666, 0.3333, 0.5000: one unit short, and 1/6 loses the most
        assertEquals(listOf("0.1667", "0.3333", "0.5000"), shares("1", "2", "3"))
    }

    @Test
    fun `equal remainders go to the earlier entry`() {
        assertEquals(listOf("0.3334", "0.3333", "0.3333"), shares("1", "1", "1"))
    }

    @Test
    fun `shares always sum to exactly one`() {
        listOf(
            listOf("1", "1", "1"),
            listOf("1", "1", "1", "1", "1", "1", "1"),
            listOf("0.01", "999.99", "0.01"),
            listOf("150", "-50"),
            listOf("2", "-1", "2"),
        ).forEach { amounts ->
            val total = amounts.map(::BigDecimal).fold(BigDecimal.ZERO, BigDecimal::add)
            val shares = sharesOf(amounts.map(::BigDecimal), total)!!
            assertEquals(0, BigDecimal.ONE.compareTo(shares.fold(BigDecimal.ZERO, BigDecimal::add)), "$amounts")
        }
    }

    @Test
    fun `a negative amount keeps a negative share`() {
        assertEquals(listOf("1.5000", "-0.5000"), shares("150", "-50"))
    }

    @Test
    fun `a zero total has no shares`() {
        assertNull(sharesOf(listOf(BigDecimal("100"), BigDecimal("-100")), BigDecimal.ZERO))
    }

    @Test
    fun `a single amount is the whole`() {
        assertEquals(listOf("1.0000"), shares("42"))
    }

    private fun shares(vararg amounts: String): List<String> {
        val values = amounts.map(::BigDecimal)
        return sharesOf(values, values.fold(BigDecimal.ZERO, BigDecimal::add))!!.map { it.toPlainString() }
    }
}

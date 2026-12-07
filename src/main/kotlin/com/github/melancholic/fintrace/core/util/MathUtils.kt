package com.github.melancholic.fintrace.core.util

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.util.*

object MathUtils {

    val RATE_PRECISION = MathContext(10, RoundingMode.HALF_EVEN)
    private const val SHARE_SCALE = 4
    private const val FALLBACK_MINOR_UNITS = 4

    fun BigDecimal.divideWithDefaultPrecision(divisor: BigDecimal): BigDecimal =
        divide(divisor, 4, RoundingMode.HALF_EVEN)

    fun BigDecimal.divideAs128Decimal(divisor: BigDecimal): BigDecimal = divide(divisor, MathContext.DECIMAL128)

    // largest remainder: floor every share, then hand the units left over to the largest remainders, so they sum to 1
    fun sharesOf(amounts: List<BigDecimal>, total: BigDecimal): List<BigDecimal>? {
        if (total.signum() == 0) return null
        val exact = amounts.map { it.divide(total, MathContext.DECIMAL128) }
        val floored = exact.map { it.setScale(SHARE_SCALE, RoundingMode.FLOOR) }
        val unit = BigDecimal.ONE.movePointLeft(SHARE_SCALE)
        val leftover = (BigDecimal.ONE - floored.fold(BigDecimal.ZERO, BigDecimal::add)).divide(unit).toInt()
        val bumped = exact.indices
            .sortedByDescending { exact[it] - floored[it] }
            .take(leftover)
            .toSet()
        return floored.mapIndexed { i, share -> if (i in bumped) share + unit else share }
    }

    fun changeRatioOf(change: BigDecimal, base: BigDecimal): BigDecimal? =
        base.takeIf { it.signum() != 0 }?.let { change.divideWithDefaultPrecision(it.abs()) }

    fun roundToMinorUnits(amount: BigDecimal, currency: String): BigDecimal =
        amount.setScale(minorUnits(currency), RoundingMode.HALF_EVEN)

    // a currency without minor units in ISO 4217 (XAU and the other metals) keeps the database's scale
    private fun minorUnits(currency: String): Int =
        Currency.getInstance(currency)
            .defaultFractionDigits.takeIf { it >= 0 } ?: FALLBACK_MINOR_UNITS

}
package com.example.data

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale

/**
 * High-precision decimal math and formatting helpers for Capital Allocation.
 * Avoids 32-bit Int overflow (`roundToInt()`), scientific notation (`2.0E10`),
 * IEEE-754 summation drift (0.1 + 0.2), and non-finite (NaN / Infinity) values.
 */
object MoneyMath {
    /**
     * Maximum supported monetary amount: 999,999,999,999.99 (~1 trillion).
     * Exact to the cent in IEEE-754 Double (2^53 ≈ 9e15 cents -> 9e13 currency units).
     */
    val MAX_MONEY_DECIMAL: BigDecimal = BigDecimal("999999999999.99")
    const val MAX_MONEY_AMOUNT: Double = 999_999_999_999.99
    private const val MAX_INTEGER_DIGITS = 12
    private const val MAX_FRACTION_DIGITS = 2

    fun toSafeDecimal(amount: Double): BigDecimal {
        if (!amount.isFinite()) return BigDecimal.ZERO
        val bd = BigDecimal.valueOf(amount).setScale(MAX_FRACTION_DIGITS, RoundingMode.HALF_UP)
        return when {
            bd < BigDecimal.ZERO -> BigDecimal.ZERO
            bd > MAX_MONEY_DECIMAL -> MAX_MONEY_DECIMAL
            else -> bd
        }
    }

    fun sanitizeAmount(amount: Double): Double {
        if (!amount.isFinite() || amount <= 0.0) return 0.0
        return toSafeDecimal(amount).toDouble()
    }

    fun isValidDecimalInput(input: String): Boolean {
        if (input.isEmpty()) return true
        if (input.length > MAX_INTEGER_DIGITS + 1 + MAX_FRACTION_DIGITS) return false
        if (!input.all { it.isDigit() || it == '.' }) return false
        val dotCount = input.count { it == '.' }
        if (dotCount > 1) return false
        val intPart = input.substringBefore('.')
        val fracPart = input.substringAfter('.', "")
        if (intPart.length > MAX_INTEGER_DIGITS) return false
        if (fracPart.length > MAX_FRACTION_DIGITS) return false
        return true
    }

    fun parseValidAmount(input: String): Double? {
        val trimmed = input.trim()
        if (trimmed.isEmpty() || !isValidDecimalInput(trimmed)) return null
        val bd = trimmed.toBigDecimalOrNull() ?: return null
        if (bd < BigDecimal.ZERO || bd > MAX_MONEY_DECIMAL) return null
        return bd.setScale(MAX_FRACTION_DIGITS, RoundingMode.HALF_UP).toDouble()
    }

    fun formatMoney(amount: Double, symbol: String): String {
        val negative = amount.isFinite() && amount < 0.0
        val absBd = if (!amount.isFinite()) {
            BigDecimal.ZERO
        } else {
            BigDecimal.valueOf(kotlin.math.abs(amount)).setScale(MAX_FRACTION_DIGITS, RoundingMode.HALF_UP)
        }
        val clamped = if (absBd > MAX_MONEY_DECIMAL) MAX_MONEY_DECIMAL else absBd
        val hasCents = clamped.remainder(BigDecimal.ONE).compareTo(BigDecimal.ZERO) != 0
        val formatter = NumberFormat.getNumberInstance(Locale.US).apply {
            minimumFractionDigits = if (hasCents) 2 else 0
            maximumFractionDigits = 2
            roundingMode = RoundingMode.HALF_UP
        }
        val prefix = if (negative) "-" else ""
        return "$prefix$symbol${formatter.format(clamped)}"
    }

    /**
     * Compact money label for tight spaces (e.g., inside the 115dp donut ring center),
     * falling back to exact [formatMoney] whenever the formatted string already fits.
     */
    fun formatCompactMoney(amount: Double, symbol: String): String {
        val full = formatMoney(amount, symbol)
        if (full.length <= 12) return full
        val negative = amount.isFinite() && amount < 0.0
        val absBd = if (!amount.isFinite()) {
            BigDecimal.ZERO
        } else {
            BigDecimal.valueOf(kotlin.math.abs(amount)).setScale(MAX_FRACTION_DIGITS, RoundingMode.HALF_UP)
        }
        val (divisor, suffix) = when {
            absBd >= BigDecimal("1000000000000") -> BigDecimal("1000000000000") to "T"
            absBd >= BigDecimal("1000000000") -> BigDecimal("1000000000") to "B"
            absBd >= BigDecimal("1000000") -> BigDecimal("1000000") to "M"
            else -> return full
        }
        val scaled = absBd.divide(divisor, 2, RoundingMode.HALF_UP).stripTrailingZeros()
        val prefix = if (negative) "-" else ""
        return "$prefix$symbol${scaled.toPlainString()}$suffix"
    }

    fun formatEditableNumber(amount: Double): String {
        if (!amount.isFinite() || amount <= 0.0) return ""
        val bd = toSafeDecimal(amount)
        val hasCents = bd.remainder(BigDecimal.ONE).compareTo(BigDecimal.ZERO) != 0
        return if (hasCents) {
            bd.setScale(MAX_FRACTION_DIGITS, RoundingMode.HALF_UP).toPlainString()
        } else {
            bd.setScale(0, RoundingMode.HALF_UP).toPlainString()
        }
    }

    fun computePercentageInt(part: Double, total: Double): Int {
        if (!part.isFinite() || !total.isFinite() || part <= 0.0 || total <= 0.0) return 0
        val p = toSafeDecimal(part)
        val t = toSafeDecimal(total)
        if (t.compareTo(BigDecimal.ZERO) <= 0) return 0
        val pct = p.multiply(BigDecimal(100))
            .divide(t, 0, RoundingMode.HALF_UP)
            .toLong()
            .coerceIn(0L, 999_999L)
        return pct.toInt()
    }

    fun computeFractionFloat(part: Double, total: Double): Float {
        if (!part.isFinite() || !total.isFinite() || part <= 0.0 || total <= 0.0) return 0f
        val p = toSafeDecimal(part)
        val t = toSafeDecimal(total)
        if (t.compareTo(BigDecimal.ZERO) <= 0) return 0f
        return p.divide(t, 6, RoundingMode.HALF_UP).toFloat().coerceIn(0f, 1f)
    }
}

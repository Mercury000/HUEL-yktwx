package com.mercury.yktwx.platform

import com.ionspin.kotlin.bignum.decimal.BigDecimal
import com.ionspin.kotlin.bignum.decimal.RoundingMode

class PlatformDecimal private constructor(private val value: BigDecimal, val scale: Int) : Comparable<PlatformDecimal> {
    fun signum(): Int = value.signum()

    fun stripTrailingZeros(): PlatformDecimal {
        if (signum() == 0) return ZERO
        val expanded = value.toStringExpanded()
        val digits = expanded.filter { it in '0'..'9' }
        val fraction = expanded.substringAfter('.', "").length
        return PlatformDecimal(value, fraction - digits.takeLastWhile { it == '0' }.length)
    }

    fun setScale(targetScale: Int, halfUp: Boolean = true): PlatformDecimal {
        if (targetScale >= scale) return if (targetScale == scale) this else PlatformDecimal(value, targetScale)
        val shift = minOf(0L, targetScale.toLong())
        val rounded = value.moveDecimalPoint(shift)
            .scale(targetScale - shift, RoundingMode.ROUND_HALF_AWAY_FROM_ZERO).removeScale().moveDecimalPoint(-shift)
        if (!halfUp && rounded.compareTo(value) != 0) throw ArithmeticException("Rounding necessary")
        return PlatformDecimal(rounded, targetScale)
    }

    fun toCentsExact(): Long = (value * BigDecimal.fromInt(100)).longValue(exactRequired = true)

    fun toLongExact(): Long = value.longValue(exactRequired = true)

    fun toIntExact(): Int = value.intValue(exactRequired = true)

    operator fun plus(other: PlatformDecimal): PlatformDecimal =
        PlatformDecimal(value + other.value, maxOf(scale, other.scale))

    operator fun minus(other: PlatformDecimal): PlatformDecimal =
        PlatformDecimal(value - other.value, maxOf(scale, other.scale))

    override fun compareTo(other: PlatformDecimal): Int = value.compareTo(other.value)

    fun toPlainString(): String {
        val expanded = value.toStringExpanded()
        val integer = expanded.substringBefore('.')
        if (scale <= 0) return integer
        return integer + "." + expanded.substringAfter('.', "").padEnd(scale, '0')
    }

    override fun equals(other: Any?): Boolean =
        other is PlatformDecimal && scale == other.scale && compareTo(other) == 0

    override fun hashCode(): Int = 31 * toPlainString().hashCode() + scale

    override fun toString(): String = toPlainString()

    companion object {
        val ZERO = PlatformDecimal(BigDecimal.ZERO, 0)

        fun fromCents(cents: Long): PlatformDecimal =
            PlatformDecimal(BigDecimal.fromLong(cents) * BigDecimal.parseString("0.01"), 2)

        fun parseOrNull(raw: String): PlatformDecimal? = runCatching { parse(raw) }.getOrNull()

        fun parse(raw: String): PlatformDecimal {
            val text = if (raw.all { it.code < 128 }) raw else buildString {
                for (character in raw) append(character.digitToIntOrNull()?.digitToChar() ?: character)
            }
            val exponentIndex = text.indexOfAny(charArrayOf('e', 'E'))
            val mantissa = if (exponentIndex >= 0) text.substring(0, exponentIndex) else text
            val exponent = if (exponentIndex >= 0) text.substring(exponentIndex + 1).toInt() else 0
            val unsigned = if (mantissa.startsWith('-') || mantissa.startsWith('+')) mantissa.drop(1) else mantissa
            val fraction = unsigned.substringAfter('.', "")
            val digits = unsigned.substringBefore('.') + fraction
            require(digits.isNotEmpty() && digits.all { it in '0'..'9' })
            val scale = fraction.length.toLong() - exponent
            require(scale in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) { "Decimal scale overflow" }
            val integerDigits = maxOf(1L, digits.length - scale)
            require(integerDigits + maxOf(0L, scale + 1) < Int.MAX_VALUE) { "Decimal expansion overflow" }
            val magnitude = BigDecimal.parseString(digits).moveDecimalPoint(-scale)
            return PlatformDecimal(if (mantissa.startsWith('-')) -magnitude else magnitude, scale.toInt())
        }
    }
}

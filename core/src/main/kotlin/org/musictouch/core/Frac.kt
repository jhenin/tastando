package org.musictouch.core

/**
 * An exact fraction, used for every musical time and duration so that triplets and other
 * tuplets never drift. Times are counted in quarter notes from the start of the score.
 */
class Frac private constructor(val num: Long, val den: Long) : Comparable<Frac> {

    operator fun plus(o: Frac) = of(num * o.den + o.num * den, den * o.den)
    operator fun minus(o: Frac) = of(num * o.den - o.num * den, den * o.den)
    operator fun times(o: Frac) = of(num * o.num, den * o.den)
    operator fun div(o: Frac) = of(num * o.den, den * o.num)
    operator fun times(n: Int) = of(num * n, den)
    operator fun div(n: Int) = of(num, den * n)
    operator fun unaryMinus() = of(-num, den)

    override fun compareTo(other: Frac): Int = (num * other.den).compareTo(other.num * den)
    override fun equals(other: Any?) = other is Frac && num == other.num && den == other.den
    override fun hashCode() = 31 * num.hashCode() + den.hashCode()
    override fun toString() = if (den == 1L) "$num" else "$num/$den"

    fun toDouble() = num.toDouble() / den
    val isZero get() = num == 0L
    val sign get() = num.sign()

    /** The largest integer not greater than this. */
    fun floor(): Long = Math.floorDiv(num, den)

    /** The remainder of this divided by [m], always in [0, m). */
    fun mod(m: Frac): Frac = this - m * of(((this / m).floor()), 1)

    companion object {
        val ZERO = Frac(0, 1)
        val ONE = Frac(1, 1)

        fun of(num: Long, den: Long = 1): Frac {
            require(den != 0L) { "zero denominator" }
            val g = gcd(Math.abs(num), Math.abs(den)).coerceAtLeast(1)
            val s = if (den < 0) -1 else 1
            return Frac(s * num / g, s * den / g)
        }

        fun of(num: Int, den: Int = 1) = of(num.toLong(), den.toLong())

        private tailrec fun gcd(a: Long, b: Long): Long = if (b == 0L) a else gcd(b, a % b)
    }
}

private fun Long.sign() = if (this > 0) 1 else if (this < 0) -1 else 0

fun max(a: Frac, b: Frac) = if (a >= b) a else b
fun min(a: Frac, b: Frac) = if (a <= b) a else b

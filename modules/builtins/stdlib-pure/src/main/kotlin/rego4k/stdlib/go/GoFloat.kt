package rego4k.stdlib.go

import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.math.RoundingMode
import rego4k.optins.Rego4kVolatile

/**
 * Emulates Go's `big.Float` with the 64-bit mantissa that OPA uses for non-integer arithmetic.
 * Thus the results, for example of `1 / 3`, are the same as in OPA, digit for digit.
 * A function with a parameter `prec` rounds to a mantissa of `prec` bits. For example, `product` in OPA
 * multiplies with the 53-bit mantissa of `big.NewFloat(1)`.
 */
@Rego4kVolatile object GoFloat {
    data class F(val neg: Boolean, val m: BigInteger, val e: Int) // value = (-1)^neg * m * 2^e

    /** The precision of a `big.Float` that Go reads from a text (`SetString`). */
    const val PREC = 64

    fun of(d: BigDecimal, prec: Int = PREC): F {
        val u = d.unscaledValue()
        val s = d.scale()
        val (p, q) = if (s > 0) u to BigInteger.TEN.pow(s) else u.multiply(BigInteger.TEN.pow(-s)) to BigInteger.ONE
        return round(p.signum() < 0, p.abs(), q, 0, prec)
    }

    /** Rounds (num/den) * 2^e2 to a mantissa of [prec] bits, half to even. As in Go, a zero keeps the sign [neg]. */
    fun round(neg: Boolean, num: BigInteger, den: BigInteger, e2: Int, prec: Int = PREC): F {
        if (num.signum() == 0) return F(neg, BigInteger.ZERO, 0)
        var e = num.bitLength() - den.bitLength() - prec
        while (true) {
            val (n, d) = if (e <= 0) num.shiftLeft(-e) to den else num to den.shiftLeft(e)
            val qr = n.divideAndRemainder(d)
            var quot = qr[0]
            val bl = quot.bitLength()
            if (bl > prec) { e++; continue }
            if (bl < prec) { e--; continue }
            val cmp = qr[1].shiftLeft(1).compareTo(d)
            if (cmp > 0 || (cmp == 0 && quot.testBit(0))) quot = quot.add(BigInteger.ONE)
            var ee = e
            if (quot.bitLength() > prec) { quot = quot.shiftRight(1); ee++ }
            return F(neg, quot, ee + e2)
        }
    }

    fun toDecimalExact(f: F): BigDecimal {
        if (f.m.signum() == 0) return BigDecimal.ZERO
        val abs = if (f.e >= 0) BigDecimal(f.m.shiftLeft(f.e)) else BigDecimal(f.m).divide(BigDecimal(BigInteger.TWO.pow(-f.e)))
        return if (f.neg) abs.negate() else abs
    }

    /** Returns the shortest decimal that rounds back to [f], a `big.Float` with a mantissa of [prec] bits. */
    fun toDecimal(f: F, prec: Int = PREC): BigDecimal {
        if (f.m.signum() == 0) return BigDecimal.ZERO
        val exact = toDecimalExact(f)
        for (n in 1..40) {
            val d = exact.round(MathContext(n, RoundingMode.HALF_EVEN))
            if (of(d, prec) == f) return d
        }
        return exact
    }

    private fun parts(f: F): Pair<BigInteger, Int> = (if (f.neg) f.m.negate() else f.m) to f.e

    fun add(a: F, b: F): F {
        val (ma, ea) = parts(a)
        val (mb, eb) = parts(b)
        val e = minOf(ea, eb)
        val sum = ma.shiftLeft(ea - e).add(mb.shiftLeft(eb - e))
        return round(sum.signum() < 0, sum.abs(), BigInteger.ONE, e)
    }

    fun mul(a: F, b: F, prec: Int = PREC): F = round(a.neg != b.neg, a.m.multiply(b.m), BigInteger.ONE, a.e + b.e, prec)

    fun quo(a: F, b: F): F = round(a.neg != b.neg, a.m, b.m, a.e - b.e)

    fun neg(a: F) = a.copy(neg = !a.neg)
}

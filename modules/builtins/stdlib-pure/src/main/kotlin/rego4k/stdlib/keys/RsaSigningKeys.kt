package rego4k.stdlib.keys

import rego4k.stdlib.keys.Keys.KeyError
import java.math.BigInteger
import java.math.BigInteger.ONE
import java.math.BigInteger.TWO
import java.security.spec.RSAPrivateCrtKeySpec
import rego4k.optins.Rego4kVolatile

/**
 * The checks of Go's `crypto/rsa` before it signs with a private key: the size of the key (`checkPublicKeySize`), then
 * `PrivateKey.precompute` with the checks of `crypto/internal/fips140/rsa`: `NewPrivateKey` or
 * `NewPrivateKeyWithPrecomputation`, then `checkPrivateKey`. The values of the key must agree, for example `p * q = n`.
 */
@Rego4kVolatile object RsaSigningKeys {
    /** The Java key of the Go [key], or a [KeyError] with Go's message. */
    fun spec(key: GoKey.RsaPrivateKey): RSAPrivateCrtKeySpec {
        val bits = key.n.bitLength()
        if (bits < 1024) throw KeyError("crypto/rsa: $bits-bit keys are insecure (see https://go.dev/pkg/crypto/rsa#hdr-Minimum_key_size)")
        val n = Modulus.of(key.n)
        val p = Modulus.of(key.p)
        val q = Modulus.of(key.q)
        val d = n.reduced(key.d)
        val crt = key.crt?.let { (dp, dq, qi) -> Crt(dp, dq, p.reduced(qi)) } ?: computedCrt(d, p, q)
        check(n, key.e, d, p, q, crt)
        return RSAPrivateCrtKeySpec(key.n, key.e, d, p.value, q.value, crt.dp, crt.dq, crt.qInv)
    }

    /** The CRT values `d mod (p - 1)`, `d mod (q - 1)` and `q⁻¹ mod p`. */
    private data class Crt(val dp: BigInteger, val dq: BigInteger, val qInv: BigInteger)

    /** Go's `newPrivateKey`: the CRT values of a key that does not have them. */
    private fun computedCrt(d: BigInteger, p: Modulus, q: Modulus): Crt {
        val dp = d.mod(p.minusOne().value)
        val dq = d.mod(q.minusOne().value)
        if (!p.value.testBit(0)) throw KeyError("crypto/rsa: p is even")
        return Crt(dp, dq, q.value.mod(p.value).modPow(p.value - TWO, p.value))
    }

    /** Go's `checkPrivateKey`, with `checkPublicKey`. */
    private fun check(n: Modulus, e: BigInteger, d: BigInteger, p: Modulus, q: Modulus, crt: Crt) {
        if (!n.value.testBit(0)) throw KeyError("crypto/rsa: public modulus is even")
        if (e < TWO) throw KeyError("crypto/rsa: public exponent too small or negative")
        if (!e.testBit(0)) throw KeyError("crypto/rsa: public exponent is even")
        if (e > BigInteger.valueOf(Int.MAX_VALUE.toLong())) throw KeyError("crypto/rsa: public exponent too large")
        fun invalidPrime() = KeyError("crypto/rsa: invalid prime")
        if (!n.holds(p.value) || !n.holds(q.value)) throw invalidPrime()
        if (p.value * q.value % n.value != BigInteger.ZERO) throw KeyError("crypto/rsa: p * q != n")
        val pMinusOne = try { p.minusOne() } catch (_: KeyError) { throw invalidPrime() }
        if (!pMinusOne.holds(crt.dp) || e * crt.dp % pMinusOne.value != ONE) throw KeyError("crypto/rsa: invalid CRT exponent")
        val qMinusOne = try { q.minusOne() } catch (_: KeyError) { throw invalidPrime() }
        if (!qMinusOne.holds(crt.dq) || e * crt.dq % qMinusOne.value != ONE) throw KeyError("crypto/rsa: invalid CRT exponent")
        if (q.value * crt.qInv % p.value != ONE) throw KeyError("crypto/rsa: invalid CRT coefficient")
        if (d % pMinusOne.value != crt.dp) throw KeyError("crypto/rsa: d does not match dP")
        if (d % qMinusOne.value != crt.dq) throw KeyError("crypto/rsa: d does not match dQ")
        if (p.value == q.value) throw KeyError("crypto/rsa: p == q")
        if ((p.value - q.value).abs().bitLength() <= n.bits / 2 - 100) throw KeyError("crypto/rsa: |p - q| too small")
        if (d.bitLength() <= n.bits / 2) throw KeyError("crypto/rsa: d too small")
    }

    /**
     * A modulus of Go's `bigmod`. Its number has limbs of 64 bits. A number with more bytes than the limbs "overflows the
     * modulus size". A number that is not less than the modulus "overflows the modulus".
     */
    private class Modulus private constructor(val value: BigInteger) {
        val bits = value.bitLength()
        private val limbs = (bits + 63) / 64

        /** The number fits in the limbs and is less than the modulus. */
        fun holds(x: BigInteger): Boolean = bytes(x) <= limbs * 8 && x < value

        /** Go's `Nat.SetBytes`: the number [x], which must be less than the modulus. */
        fun reduced(x: BigInteger): BigInteger {
            if (bytes(x) > limbs * 8) throw KeyError("input overflows the modulus size")
            if (x >= value) throw KeyError("input overflows the modulus")
            return x
        }

        fun minusOne(): Modulus = of(value - ONE)

        companion object {
            /** Go's `bigmod.NewModulus`. */
            fun of(value: BigInteger): Modulus = if (value > ONE) Modulus(value) else throw KeyError("modulus must be > 1")

            /** The number of bytes of Go's `big.Int.Bytes`. */
            private fun bytes(x: BigInteger): Int = (x.bitLength() + 7) / 8
        }
    }
}

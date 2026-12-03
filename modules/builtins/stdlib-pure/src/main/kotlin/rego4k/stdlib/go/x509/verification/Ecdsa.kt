package rego4k.stdlib.go.x509.verification

import rego4k.stdlib.go.asn1.DerReader
import rego4k.stdlib.go.asn1.Tags
import rego4k.stdlib.go.asn1.orNull
import rego4k.stdlib.go.asn1.parseInteger
import rego4k.stdlib.go.x509.PublicKey
import java.math.BigInteger
import rego4k.optins.Rego4kVolatile

/** A point of a curve in affine coordinates. Null is the point at infinity. */
private class Point(val x: BigInteger, val y: BigInteger)

/** The arithmetic of a NIST curve y² = x³ - 3x + b modulo [p]. */
private class CurveArithmetic(val p: BigInteger) {
    fun add(a: Point?, b: Point?): Point? {
        if (a == null) return b
        if (b == null) return a
        if (a.x == b.x) return if ((a.y + b.y).mod(p).signum() == 0) null else double(a)
        val slope = (b.y - a.y) * (b.x - a.x).modInverse(p)
        return point(slope, a, b.x)
    }

    fun double(a: Point): Point? {
        if (a.y.signum() == 0) return null
        val slope = (THREE * a.x * a.x - THREE) * (TWO * a.y).modInverse(p)
        return point(slope, a, a.x)
    }

    /** The third point on the line with the [slope] through [a] and a point with the x coordinate [x], reflected. */
    private fun point(slope: BigInteger, a: Point, x: BigInteger): Point {
        val x3 = (slope * slope - a.x - x).mod(p)
        return Point(x3, (slope * (a.x - x3) - a.y).mod(p))
    }

    fun multiply(k: BigInteger, a: Point): Point? {
        var result: Point? = null
        for (i in k.bitLength() - 1 downTo 0) {
            result = result?.let(::double)
            if (k.testBit(i)) result = add(result, a)
        }
        return result
    }

    companion object {
        val TWO: BigInteger = BigInteger.valueOf(2)
        val THREE: BigInteger = BigInteger.valueOf(3)
    }
}

/**
 * crypto/ecdsa's `VerifyASN1`: true if [signature] is the DER of a valid signature (r, s) of the [digest] by the [key].
 * The JDK does not know P-224, so this function computes the signature check (FIPS 186-4, Section 6.4) itself.
 */
@Rego4kVolatile fun ecdsaVerify(key: PublicKey.Ecdsa, digest: ByteArray, signature: ByteArray): Boolean {
    val (r, s) = signatureIntegers(signature) ?: return false
    val parameters = key.curve.parameters
    val n = parameters.order
    if (r.signum() <= 0 || r >= n || s.signum() <= 0 || s >= n) return false
    // The left bits of the digest, as many as the bits of n.
    val e = BigInteger(1, digest).shiftRight(maxOf(0, digest.size * 8 - n.bitLength())).mod(n)
    val w = s.modInverse(n)
    val curve = CurveArithmetic(key.curve.p)
    val generator = Point(parameters.generator.affineX, parameters.generator.affineY)
    val sum = curve.add(curve.multiply((e * w).mod(n), generator), curve.multiply((r * w).mod(n), Point(key.x, key.y))) ?: return false
    return sum.x.mod(n) == r
}

/** crypto/ecdsa's `parseSignature`: the two INTEGERs of a SEQUENCE, with no other data. A negative integer is not valid. */
private fun signatureIntegers(signature: ByteArray): Pair<BigInteger, BigInteger>? {
    val outer = DerReader(signature)
    val inner = DerReader(outer.read(Tags.SEQUENCE) ?: return null)
    val r = inner.read(Tags.INTEGER)?.let { orNull { parseInteger(it) } } ?: return null
    val s = inner.read(Tags.INTEGER)?.let { orNull { parseInteger(it) } } ?: return null
    return if (outer.isEmpty && inner.isEmpty) r to s else null
}

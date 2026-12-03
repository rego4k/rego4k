package rego4k.stdlib.cryptography

import rego4k.builtins.BuiltinException
import rego4k.values.*
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.EdECPrivateKey
import java.security.interfaces.RSAPrivateCrtKey
import java.security.spec.ECFieldFp
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.NamedParameterSpec
import java.util.Base64
import rego4k.optins.Rego4kVolatile

/**
 * A private key as Go's `json.Marshal` writes it, with the exported fields of the Go type. OPA gives this JSON for
 * `crypto.parse_private_keys` and for the `PrivateKey` of `crypto.x509.parse_keypair`.
 */
@Rego4kVolatile object GoPrivateKeys {
    fun json(key: PrivateKey): Value = when (key) {
        // rsa.PrivateKey: the fields of rsa.PublicKey, D, Primes and Precomputed. A key with two primes has no CRTValues.
        is RSAPrivateCrtKey -> Obj.of(
            "N" to Num(key.modulus), "E" to Num(key.publicExponent), "D" to Num(key.privateExponent),
            "Primes" to Arr(listOf(Num(key.primeP), Num(key.primeQ))),
            "Precomputed" to Obj.of("Dp" to Num(key.primeExponentP), "Dq" to Num(key.primeExponentQ), "Qinv" to Num(key.crtCoefficient), "CRTValues" to Arr.EMPTY),
        )
        // ecdsa.PrivateKey: the fields of ecdsa.PublicKey and D. Go computes the public point from D. A curve has no exported fields.
        is ECPrivateKey -> {
            val point = publicPoint(key)
            Obj.of("Curve" to Obj.EMPTY, "X" to Num(point.affineX), "Y" to Num(point.affineY), "D" to Num(key.s))
        }
        // ed25519.PrivateKey is a byte slice: the seed and the public key.
        is EdECPrivateKey -> Str(Base64.getEncoder().encodeToString(ed25519(key.bytes.orElseThrow())))
        else -> throw BuiltinException("unsupported private key ${key.algorithm}")
    }

    /** The 64 bytes of Go's `ed25519.PrivateKey`. The JDK makes the key pair of a seed when the seed is the random input. */
    fun ed25519(seed: ByteArray): ByteArray {
        val generator = KeyPairGenerator.getInstance("Ed25519")
        generator.initialize(NamedParameterSpec.ED25519, object : SecureRandom() {
            override fun nextBytes(bytes: ByteArray) { seed.copyInto(bytes) }
        })
        val encoded = generator.generateKeyPair().public.encoded // The X.509 form ends with the 32 bytes of the key.
        return seed + encoded.copyOfRange(encoded.size - 32, encoded.size)
    }

    /** The public point of [key]: d * G, with affine coordinates. */
    fun publicPoint(key: ECPrivateKey): ECPoint = multiply(key.params, key.s)

    /** The point d * G on the curve of [params], with affine coordinates (Go's `ScalarBaseMult`). */
    private fun multiply(params: ECParameterSpec, d: BigInteger): ECPoint {
        val p = (params.curve.field as ECFieldFp).p
        val a = params.curve.a
        fun add(u: ECPoint, v: ECPoint): ECPoint {
            if (u == ECPoint.POINT_INFINITY) return v
            if (v == ECPoint.POINT_INFINITY) return u
            val slope = when {
                u.affineX != v.affineX -> (v.affineY - u.affineY) * (v.affineX - u.affineX).modInverse(p)
                u.affineY == v.affineY && u.affineY.signum() != 0 -> (u.affineX.pow(2) * BigInteger.valueOf(3) + a) * (u.affineY.shiftLeft(1)).modInverse(p)
                else -> return ECPoint.POINT_INFINITY
            }.mod(p)
            val x = (slope.pow(2) - u.affineX - v.affineX).mod(p)
            return ECPoint(x, (slope * (u.affineX - x) - u.affineY).mod(p))
        }
        var result = ECPoint.POINT_INFINITY
        for (i in d.bitLength() - 1 downTo 0) {
            result = add(result, result)
            if (d.testBit(i)) result = add(result, params.generator)
        }
        return result
    }
}

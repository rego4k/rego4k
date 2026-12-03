package rego4k.stdlib.keys

import java.math.BigInteger
import java.security.interfaces.ECPublicKey
import java.security.interfaces.EdECPublicKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.ECPrivateKeySpec
import java.security.spec.ECPublicKeySpec
import java.security.spec.RSAPublicKeySpec
import rego4k.optins.Rego4kVolatile

/**
 * A key as Go holds it: the result of jwx's `jwk.Export`, or the public key of a PEM block. [goType] is the name of its
 * Go type, as `%T` writes it in the messages of jwx. A key holds only its values. [Keys] makes the Java key when it
 * signs or verifies, as Go makes its key only when jwx exports it.
 */
@Rego4kVolatile sealed class GoKey(val goType: String) {
    class Bytes(val bytes: ByteArray) : GoKey("[]uint8")
    class RsaPublicKey(val spec: RSAPublicKeySpec) : GoKey("*rsa.PublicKey")

    /**
     * Go's `rsa.PrivateKey` of two primes. [crt] holds `dp`, `dq` and `qi`, or is null if the JWK does not have all three.
     * Then Go computes them when it signs.
     */
    class RsaPrivateKey(
        val n: BigInteger, val e: BigInteger, val d: BigInteger, val p: BigInteger, val q: BigInteger, val crt: List<BigInteger>?,
    ) : GoKey("*rsa.PrivateKey")

    class EcdsaPublicKey(val spec: ECPublicKeySpec) : GoKey("*ecdsa.PublicKey")
    class EcdsaPrivateKey(val spec: ECPrivateKeySpec, val public: EcdsaPublicKey) : GoKey("*ecdsa.PrivateKey")

    /** Go's `ed25519.PublicKey`: the 32 bytes of `x`. */
    class Ed25519PublicKey(val x: ByteArray) : GoKey("ed25519.PublicKey")

    /** Go's `ed25519.PrivateKey`: the 32 bytes of the seed `d`, then the bytes of its public key. */
    class Ed25519PrivateKey(val seed: ByteArray, val public: Ed25519PublicKey) : GoKey("ed25519.PrivateKey") {
        val bytes get() = seed + public.x
    }

    /** A key that no algorithm of a JWS uses, for example an X25519 key (`*ecdh.PublicKey`). */
    class Unusable(goType: String) : GoKey(goType)

    /** The public key, as Go's `crypto.Signer.Public` gives it for a private key. Another key does not change. */
    fun public(): GoKey = when (this) {
        is RsaPrivateKey -> RsaPublicKey(RSAPublicKeySpec(n, e))
        is EcdsaPrivateKey -> public
        is Ed25519PrivateKey -> public
        else -> this
    }

    companion object {
        /** The Go key of a Java public key of a PEM block. */
        fun of(key: java.security.PublicKey): GoKey = when (key) {
            is RSAPublicKey -> RsaPublicKey(RSAPublicKeySpec(key.modulus, key.publicExponent))
            is ECPublicKey -> EcdsaPublicKey(ECPublicKeySpec(key.w, key.params))
            is EdECPublicKey if key.params.name == "Ed25519" -> key.encoded.let { Ed25519PublicKey(it.copyOfRange(it.size - 32, it.size)) }
            else -> Unusable(key.algorithm)
        }
    }
}

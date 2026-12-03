package rego4k.stdlib.keys

import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPrivateKeySpec
import java.security.spec.ECPublicKeySpec
import java.security.spec.NamedParameterSpec
import java.security.spec.RSAPublicKeySpec
import rego4k.stdlib.keys.Jwk.KeyType
import rego4k.stdlib.keys.Keys.KeyError
import rego4k.optins.Rego4kVolatile

/**
 * A JWK after the checks of jwx's `jwk.Parse`: its Go [type], its members with base64 bytes (the last of each name), its
 * `crv`, `alg` and `kid`. As in jwx, it makes the key of Go only when [export] or [signingKey] asks for it. Thus the
 * errors of a key that does not fit an algorithm occur when a builtin signs or verifies.
 */
@Rego4kVolatile class JwkKey(val type: KeyType, val bytes: Map<String, ByteArray>, val crv: String, val alg: String?, val kid: String?) {
    /** The destination of jwx's `jwk.Export`: a pointer to a variable of a Go type. [goType] is its `%T`. */
    enum class Destination(val goType: String) {
        ANY("*interface {}"), BYTES("*[]uint8"), RSA_PRIVATE_KEY("*rsa.PrivateKey"), ECDSA_PRIVATE_KEY("*ecdsa.PrivateKey"),
        ED25519_PRIVATE_KEY("*ed25519.PrivateKey"),
    }

    private val goName = "*jwk.${type.goName}"

    /** A failure of an exporter of jwx to make the key. */
    private class BuildError(message: String) : Exception(message)

    /**
     * jwx's `jwk.Export` into the [destination]. The exporter of an RSA, EC or symmetric key accepts only the destinations
     * of its key. The exporter of an OKP key makes its key for each destination, so that `AssignIfCompatible` can fail.
     */
    fun export(destination: Destination): GoKey {
        val raw = try {
            raw(destination) ?: throw KeyError("jwk.Export: no suitable exporter found for key type '$goName'")
        } catch (e: BuildError) {
            throw KeyError("jwk.Export: failed to export jwk.Key to raw format: ${e.message}")
        }
        return assign(destination, raw)
            ?: throw KeyError("jwk.Export: failed to assign key: argument to AssignIfCompatible() must be compatible with ${raw.goType} (was ${destination.goType})")
    }

    /**
     * jwx's `jwsbb.Sign` and `keyconv`: the key that signs with [alg]. A key of another type is an error, with the message
     * of jwx.
     */
    fun signingKey(alg: String): GoKey {
        val (destination, required, failure) = when (alg.take(2)) {
            "HS" -> Triple(Destination.BYTES, "[]byte", "keyconv: failed to produce []byte")
            "RS", "PS" -> Triple(Destination.RSA_PRIVATE_KEY, "*rsa.PrivateKey", "failed to produce rsa.PrivateKey")
            "ES" -> Triple(Destination.ECDSA_PRIVATE_KEY, "*ecdsa.PrivateKey", "keyconv: failed to produce ecdsa.PrivateKey")
            else -> Triple(Destination.ED25519_PRIVATE_KEY, "ed25519.PrivateKey", "failed to produce ed25519.PrivateKey")
        }
        return try {
            export(destination)
        } catch (e: KeyError) {
            throw KeyError("jwsbb.Sign: invalid key type $goName. $required is required: $failure from $goName: ${e.message}")
        }
    }

    /** The key of the exporter of jwx for the [destination], or null if the exporter does not accept the destination. */
    private fun raw(destination: Destination): GoKey? {
        val accepts = destination == Destination.ANY || when (type) {
            KeyType.OCT -> destination == Destination.BYTES
            KeyType.RSA_PRIVATE -> destination == Destination.RSA_PRIVATE_KEY
            KeyType.EC_PRIVATE -> destination == Destination.ECDSA_PRIVATE_KEY
            KeyType.OKP_PUBLIC, KeyType.OKP_PRIVATE -> true
            KeyType.RSA_PUBLIC, KeyType.EC_PUBLIC -> false
        }
        if (!accepts) return null
        return when (type) {
            KeyType.OCT -> GoKey.Bytes(bytes.getValue("k"))
            KeyType.RSA_PUBLIC -> GoKey.RsaPublicKey(RSAPublicKeySpec(int("n"), int("e")))
            KeyType.RSA_PRIVATE -> rsaPrivateKey()
            KeyType.EC_PUBLIC -> ecdsaPublicKey()
            KeyType.EC_PRIVATE -> GoKey.EcdsaPrivateKey(ECPrivateKeySpec(int("d"), curve()), ecdsaPublicKey())
            KeyType.OKP_PUBLIC -> try { okpPublicKey() } catch (e: BuildError) { throw BuildError("jwk.OKPPublicKey: failed to build public key: ${e.message}") }
            KeyType.OKP_PRIVATE -> try { okpPrivateKey() } catch (e: BuildError) { throw BuildError("jwk.OKPPrivateKey: failed to build private key: ${e.message}") }
        }
    }

    /** blackmagic's `AssignIfCompatible`: the [raw] key in the [destination], or null if its type does not fit. */
    private fun assign(destination: Destination, raw: GoKey): GoKey? = when (destination) {
        Destination.ANY -> raw
        // An Ed25519 key is a byte slice in Go, so Go assigns it to a []byte.
        Destination.BYTES -> when (raw) {
            is GoKey.Ed25519PublicKey -> GoKey.Bytes(raw.x)
            is GoKey.Ed25519PrivateKey -> GoKey.Bytes(raw.bytes)
            else -> raw as? GoKey.Bytes
        }
        Destination.RSA_PRIVATE_KEY -> raw as? GoKey.RsaPrivateKey
        Destination.ECDSA_PRIVATE_KEY -> raw as? GoKey.EcdsaPrivateKey
        Destination.ED25519_PRIVATE_KEY -> raw as? GoKey.Ed25519PrivateKey
    }

    private fun int(name: String) = BigInteger(1, bytes.getValue(name))

    /** jwx's `rsaJWKToRaw` for a private key: `q` and `p` must exist. */
    private fun rsaPrivateKey(): GoKey {
        for (name in listOf("q", "p")) if (name !in bytes) throw BuildError("missing \"$name\" value")
        val crt = listOf("dp", "dq", "qi").takeIf { names -> names.all { it in bytes } }?.map { int(it) }
        return GoKey.RsaPrivateKey(int("n"), int("e"), int("d"), int("p"), int("q"), crt)
    }

    /** The parameters of the curve of an EC key. The checks of `jwk.Parse` accept only P-256, P-384 and P-521. */
    private fun curve(): ECParameterSpec {
        val name = "secp${crv.substring(2)}r1"
        return AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec(name)) }.getParameterSpec(ECParameterSpec::class.java)
    }

    private fun ecdsaPublicKey() = GoKey.EcdsaPublicKey(ECPublicKeySpec(ECPoint(int("x"), int("y")), curve()))

    /** jwx's `buildOKPPublicKey`. The checks of `jwk.Parse` accept only a 32-byte `x` for Ed25519 and X25519. */
    private fun okpPublicKey(): GoKey = when (crv) {
        "Ed25519" -> GoKey.Ed25519PublicKey(bytes.getValue("x"))
        "X25519" -> GoKey.Unusable("*ecdh.PublicKey")
        else -> throw BuildError("invalid curve algorithm $crv")
    }

    /** jwx's `buildOKPPrivateKey`: for Ed25519, the public key of the seed `d` must be `x`. */
    private fun okpPrivateKey(): GoKey = when (crv) {
        "Ed25519" -> {
            val seed = bytes.getValue("d")
            val x = bytes.getValue("x")
            if (!ed25519PublicKey(seed).contentEquals(x)) throw BuildError("ed25519: invalid x value given d value")
            GoKey.Ed25519PrivateKey(seed, GoKey.Ed25519PublicKey(x))
        }
        "X25519" -> GoKey.Unusable("*ecdh.PrivateKey")
        else -> throw BuildError("invalid curve algorithm $crv")
    }

    /** The public key of an Ed25519 [seed], as Go's `ed25519.NewKeyFromSeed` makes it: a key pair from a random source that gives the seed. */
    private fun ed25519PublicKey(seed: ByteArray): ByteArray {
        val random = object : SecureRandom() {
            override fun nextBytes(bytes: ByteArray) {
                seed.copyInto(bytes)
            }
        }
        val generator = KeyPairGenerator.getInstance("Ed25519").apply { initialize(NamedParameterSpec.ED25519, random) }
        val encoded = generator.generateKeyPair().public.encoded
        return encoded.copyOfRange(encoded.size - 32, encoded.size)
    }
}

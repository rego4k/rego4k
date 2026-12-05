package rego4k.fuzz.signing

import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.signing.verifier.Key
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.NamedParameterSpec
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/**
 * The signing key and the verification key for each algorithm. The target reuses one key pair for each algorithm, so it
 * makes each pair one time. A fixed seed makes the pair the same in each run, so a finding reproduces. An `HS*`
 * algorithm has one secret for both.
 */
object SigningKeys {
    private val cache = ConcurrentHashMap<SignatureAlgorithm, Pair<Key, Key>>()

    /** The private key or secret (first) and the public key or secret (second) for [algorithm]. */
    fun of(algorithm: SignatureAlgorithm): Pair<Key, Key> = cache.getOrPut(algorithm) { make(algorithm) }

    private fun make(algorithm: SignatureAlgorithm): Pair<Key, Key> {
        if (algorithm.name.startsWith("HS")) {
            val secret = Key("a fixed secret of the fuzzer for ${algorithm.name}", algorithm)
            return secret to secret
        }
        val random = SecureRandom.getInstance("SHA1PRNG").apply { setSeed(algorithm.name.toByteArray()) }
        val generator = when (algorithm.name.take(2)) {
            "RS", "PS" -> KeyPairGenerator.getInstance("RSA").apply { initialize(2048, random) }
            "ES" -> KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec(CURVES.getValue(algorithm.name)), random) }
            else -> KeyPairGenerator.getInstance("Ed25519").apply { initialize(NamedParameterSpec.ED25519, random) }
        }
        val pair = generator.generateKeyPair()
        return Key(pem("PRIVATE KEY", pair.private.encoded), algorithm) to Key(pem("PUBLIC KEY", pair.public.encoded), algorithm)
    }

    private val CURVES = mapOf("ES256" to "secp256r1", "ES384" to "secp384r1", "ES512" to "secp521r1")

    private fun pem(type: String, der: ByteArray): String =
        "-----BEGIN $type-----\n" + Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(der) + "\n-----END $type-----\n"
}

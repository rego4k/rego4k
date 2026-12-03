package rego4k.signing.signer

import rego4k.signing.verifier.Key
import rego4k.signing.algorithms.SignatureAlgorithm
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.Base64

/** A key to sign and a key to verify, for an algorithm. The test makes each key pair with the JDK, and writes it as PEM. */
class TestKeys(val signing: Key, val verification: Key) {
    companion object {
        fun of(algorithm: SignatureAlgorithm): TestKeys {
            if (algorithm.name.startsWith("HS")) return Key("a secret of the test", algorithm).let { TestKeys(it, it) }
            val generator = when (algorithm.name.take(2)) {
                "RS", "PS" -> KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
                "ES" -> KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec(curves.getValue(algorithm.name))) }
                else -> KeyPairGenerator.getInstance("Ed25519")
            }
            val pair = generator.generateKeyPair()
            return TestKeys(Key(pem("PRIVATE KEY", pair.private.encoded), algorithm), Key(pem("PUBLIC KEY", pair.public.encoded), algorithm))
        }

        private val curves = mapOf("ES256" to "secp256r1", "ES384" to "secp384r1", "ES512" to "secp521r1")

        fun pem(type: String, der: ByteArray): String =
            "-----BEGIN $type-----\n" + Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(der) + "\n-----END $type-----\n"
    }
}

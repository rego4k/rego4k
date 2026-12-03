package rego4k.signing.signer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.signing.verifier.Key
import rego4k.signing.verifier.Query
import rego4k.signing.verifier.Sha256
import rego4k.signing.verifier.Trust
import rego4k.signing.verifier.inputs.SignedInput
import rego4k.values.*
import java.io.File
import java.time.Instant
import java.time.InstantSource

/** An upstream signs an input, and a verifier that trusts the upstream verifies it. */
class InputSignerTest {
    private val input = Obj.of("user" to Str("alice"))
    private val timestamp = Instant.parse("2026-12-01T10:00:00Z")

    @ParameterizedTest
    @EnumSource(SignatureAlgorithm::class)
    fun `signs and verifies an input with each algorithm of bundle signing`(algorithm: SignatureAlgorithm) {
        val keys = TestKeys.of(algorithm)
        val envelope = InputSigner(SigningKey("billing", keys.signing, null), InstantSource.fixed(timestamp)).sign(Query.Entrypoint("authz/allow"), input)
        val signed = SignedInput.verify(envelope, Trust.Keys(mapOf("billing" to keys.verification)))
        assertEquals(Sha256.of(input), signed.claim.input)
        assertEquals(Query.Entrypoint("authz/allow"), signed.claim.entrypoint)
        assertEquals(timestamp, signed.claim.timestamp)
        assertEquals("billing", signed.signer.keyId)
    }

    @Test
    fun `each signature has a new id`() {
        val keys = TestKeys.of(SignatureAlgorithm.ES256)
        val signer = InputSigner(SigningKey("billing", keys.signing, null))
        val trust = Trust.Keys(mapOf("billing" to keys.verification))
        val ids = (1..3).map { SignedInput.verify(signer.sign(Query.Entrypoint("authz/allow"), input), trust).claim.id }
        assertEquals(3, ids.toSet().size, ids.toString())
    }

    @Test
    fun `a signed input holds the certificate chain of the key, and verifies with the authority`() {
        val certificates = File("../verifier/src/test/kotlin/rego4k/signing/verifier/certificates")
        val text = { name: String -> certificates.resolve(name).readText() }
        val key = SigningKey("billing", Key(text("leaf.key"), SignatureAlgorithm.ES256), text("leaf.pem") + text("intermediate.pem"))
        val envelope = InputSigner(key, InstantSource.fixed(timestamp)).sign(Query.Entrypoint("authz/allow"), input)
        val signed = SignedInput.verify(envelope, Trust.Authorities(text("root.pem"), SignatureAlgorithm.ES256))
        assertEquals("CN=leaf", signed.signer.certificateChain?.leaf?.subjectX500Principal?.name)
    }
}

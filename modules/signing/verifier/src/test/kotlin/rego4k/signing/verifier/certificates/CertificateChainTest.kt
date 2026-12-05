package rego4k.signing.verifier.certificates

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.signing.verifier.DecisionVerifier
import rego4k.signing.verifier.Key
import rego4k.signing.verifier.Principal
import rego4k.signing.verifier.Query
import rego4k.signing.verifier.Trust
import rego4k.signing.verifier.envelopes.Envelope
import rego4k.signing.verifier.errors.DecisionException
import rego4k.signing.signer.DecisionSigner
import rego4k.signing.signer.SigningKey
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.stdlib.stdlib
import rego4k.values.*
import java.io.File
import java.time.Instant
import java.time.InstantSource
import rego4k.re2.Re2Engine

/**
 * A verifier that trusts only the certificate of an authority verifies a decision whose signature holds the chain of
 * the key. `make-certificates.sh` made the certificates with openssl: `root.pem` issued `intermediate.pem`, and
 * `intermediate.pem` issued the leaf certificates. `leaf.pem` is valid from 2026 to 2036, and `expired-leaf.pem` only in 2025.
 */
class CertificateChainTest {
    private val bundle = Bundle.of(listOf("authz/policy.rego" to "package authz\n\nallow if input.user == \"alice\"\n".toByteArray()))
    private val input = Obj.of("user" to Str("alice"))

    /** The text of the file [name] next to this test. */
    private fun file(name: String) = File("src/test/kotlin/rego4k/signing/verifier/certificates/$name").readText()

    /** The envelope of a decision at [timestamp], signed with the key and the chain of the leaf [leaf]. */
    private fun signed(leaf: String, timestamp: Instant = Instant.parse("2026-12-01T10:00:00Z")): String {
        val key = SigningKey("decisions", Key(file("$leaf.key"), SignatureAlgorithm.ES256), file("$leaf.pem") + file("intermediate.pem"))
        val rego = Rego(Builtins.Pure.stdlib(Re2Engine), clock = InstantSource.fixed(timestamp))
        return DecisionSigner(bundle, rego, key).sign(Query.Entrypoint("authz/allow"), input, Obj.EMPTY, null).envelope
    }

    private fun verifier(authority: String) = DecisionVerifier(Trust.Authorities(file(authority), SignatureAlgorithm.ES256))

    private fun failure(authority: String, envelope: String) = assertThrows<DecisionException> { verifier(authority).verify(envelope) }.message

    @Test
    fun `a decision verifies with the root or the intermediate as the authority`() {
        val envelope = signed("leaf")
        assertEquals(Bool.TRUE, verifier("root.pem").verify(envelope).output)
        assertEquals(Bool.TRUE, verifier("intermediate.pem").verify(envelope).output)
    }

    @Test
    fun `a decision with a changed principal does not verify`() {
        val key = SigningKey("decisions", Key(file("leaf.key"), SignatureAlgorithm.ES256), file("leaf.pem") + file("intermediate.pem"))
        val envelope = Envelope.parse(DecisionSigner(bundle, Rego(Builtins.Pure.stdlib(Re2Engine)), key).sign(Query.Entrypoint("authz/allow"), input, Obj.EMPTY, Principal("https://login.example.com", "billing")).envelope)
        assertEquals(Principal("https://login.example.com", "billing"), verifier("root.pem").verify(envelope.json()).principal)
        val changed = String(envelope.payload).replace("\"billing\"", "\"payroll\"").toByteArray()
        assertEquals(
            "no signature of the envelope verifies: the signature does not verify with the key of the certificate CN=leaf",
            failure("root.pem", Envelope(envelope.payloadType, changed, envelope.signatures).json()),
        )
    }

    @Test
    fun `a decision does not verify with an other authority`() {
        val message = failure("other-root.pem", signed("leaf"))
        assertEquals(true, message.startsWith("no signature of the envelope verifies: the certificate chain of CN=leaf does not lead to a trusted authority at 2026-12-01T10:00:00Z"), message)
    }

    @Test
    fun `the timestamp of the decision is the time of validity of the chain`() {
        val message = failure("root.pem", signed("expired-leaf"))
        assertEquals(true, message.contains("the certificate chain of CN=expired-leaf does not lead to a trusted authority at 2026-12-01T10:00:00Z"), message)
        val early = failure("root.pem", signed("leaf", Instant.parse("2025-06-01T00:00:00Z")))
        assertEquals(true, early.contains("does not lead to a trusted authority at 2025-06-01T00:00:00Z"), early)
    }

    @Test
    fun `the leaf must be a certificate for signatures`() {
        assertEquals(
            "no signature of the envelope verifies: the extended key usage of the certificate CN=tls-leaf has no codeSigning",
            failure("root.pem", signed("tls-leaf")),
        )
        assertEquals(
            "no signature of the envelope verifies: the key usage of the certificate CN=key-agreement-leaf has no digitalSignature",
            failure("root.pem", signed("key-agreement-leaf")),
        )
    }

    @Test
    fun `a signature with no chain, or a chain of an other key, does not verify`() {
        val keyOnly = SigningKey("decisions", Key(file("leaf.key"), SignatureAlgorithm.ES256), null)
        val envelope = DecisionSigner(bundle, Rego(Builtins.Pure.stdlib(Re2Engine)), keyOnly).sign(Query.Entrypoint("authz/allow"), input, Obj.EMPTY, null).envelope
        assertEquals("no signature of the envelope verifies: the signature has no certificate chain", failure("root.pem", envelope))
        val e = assertThrows<DecisionException> { SigningKey("decisions", Key(file("leaf.key"), SignatureAlgorithm.ES256), file("tls-leaf.pem")) }
        assertEquals("the certificate chain does not start with the certificate of the key", e.message)
    }

    @Test
    fun `a tampered certificate in the chain is rejected with a DecisionException, not a crash`() {
        // The JDK parses an extension of a certificate only when the code reads it, so a corrupt extension could throw a
        // CertificateParsingException from `verify`, not a DecisionException. Each single-byte change must give a DecisionException.
        val envelope = Envelope.parse(signed("leaf"))
        val signature = envelope.signatures.first()
        val leaf = signature.certificates.first()
        for (i in leaf.indices) {
            val corrupt = leaf.copyOf().also { it[i] = (it[i].toInt() xor 0xFF).toByte() }
            val tampered = Envelope(envelope.payloadType, envelope.payload, listOf(Envelope.Signature(signature.keyId, signature.sig, listOf(corrupt) + signature.certificates.drop(1)))).json()
            assertThrows<DecisionException>("byte $i") { verifier("root.pem").verify(tampered) }
        }
    }

    @Test
    fun `an authority cannot verify the secret algorithm of HMAC`() {
        val e = assertThrows<DecisionException> { Trust.Authorities(file("root.pem"), SignatureAlgorithm.HS256) }
        assertEquals("a certificate holds a public key, so it cannot verify the secret algorithm HS256", e.message)
    }
}

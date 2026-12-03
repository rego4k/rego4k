package rego4k.signing.verifier.inputs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.signing.encodings.CanonicalJson
import rego4k.signing.verifier.Key
import rego4k.signing.verifier.Query
import rego4k.signing.verifier.Sha256
import rego4k.signing.verifier.Trust
import rego4k.signing.verifier.certificates.CertificateChain
import rego4k.signing.verifier.envelopes.Envelope
import rego4k.signing.verifier.errors.DecisionException
import rego4k.signing.verifier.statements.Statement
import rego4k.values.*
import java.io.File
import java.time.Instant

/**
 * A verifier checks the signature of a signed input with the keys or the authorities of the upstreams that it trusts.
 * The test signs each envelope itself, as an upstream in another language does: the canonical JSON of the statement is
 * the payload, and the signature covers its PAE.
 */
class SignedInputTest {
    private val input = Obj.of("user" to Str("alice"))
    private val claim = InputClaim(Sha256.of(input), Query.Entrypoint("authz/allow"), Instant.parse("2026-12-01T10:00:00Z"), "0f6c9d4e")

    private fun certificate(name: String) = File("src/test/kotlin/rego4k/signing/verifier/certificates/$name").readText()

    private val leaf = Key(certificate("leaf.key"), SignatureAlgorithm.ES256)
    private val keys = Trust.Keys(mapOf("billing-2026" to Key(certificate("leaf.pem"), SignatureAlgorithm.ES256)))
    private val authorities = Trust.Authorities(certificate("root.pem"), SignatureAlgorithm.ES256)

    /** The envelope of [statement] as JSON text, signed with [key], with the [keyId] and the certificates of the files [chain] (`x5c`). */
    private fun envelope(statement: Value = claim.statement().toValue(), key: Key = leaf, keyId: String = "billing-2026", chain: List<String> = emptyList()): String {
        val unsigned = Envelope(Statement.PAYLOAD_TYPE, CanonicalJson.write(statement).toByteArray(), emptyList())
        val der = chain.flatMap { CertificateChain.pem(certificate(it)).der() }
        return Envelope(unsigned.payloadType, unsigned.payload, listOf(Envelope.Signature(keyId, key.sign(unsigned.pae()), der))).json()
    }

    /** The worked example of the README of the verifier: the payload of a signed input in another language. */
    @Test
    fun `the payload of a signed input is the canonical JSON of the statement`() {
        assertEquals(16, CanonicalJson.write(input).length)
        val example = InputClaim(Sha256.of(input), Query.Entrypoint("authz/allow"), Instant.parse("2026-12-01T10:00:00Z"), "0f6c9d4e-5a1b-4f7e-9c2d-3b8a6e1f4d07")
        val payload = CanonicalJson.write(example.statement().toValue())
        assertEquals(
            """{"_type":"https://in-toto.io/Statement/v1","predicate":{"entrypoint":"authz/allow","id":"0f6c9d4e-5a1b-4f7e-9c2d-3b8a6e1f4d07",""" +
                """"timestamp":"2026-12-01T10:00:00Z"},"predicateType":"https://rego4k.dev/input/v1",""" +
                """"subject":[{"digest":{"sha256":"a5cd97f8496e61268797de605913bd8a29ac3af68ec6af1bea67fdb50c2c0ebf"},"name":"input"}]}""",
            payload,
        )
        assertEquals(325, payload.toByteArray().size)
        val pae = Envelope(Statement.PAYLOAD_TYPE, payload.toByteArray(), emptyList()).pae()
        assertEquals("DSSEv1 28 application/vnd.in-toto+json 325 {\"_type\"", String(pae).take(51))
    }

    @Test
    fun `a signed input verifies with the key of the upstream, and names its key ID`() {
        val envelope = envelope()
        val signed = SignedInput.verify(envelope, keys)
        assertEquals(claim, signed.claim)
        assertEquals(envelope, signed.envelope)
        assertEquals("billing-2026", signed.signer.keyId)
        assertNull(signed.signer.certificateChain)
        signed.checkFor(Sha256.of(input), Query.Entrypoint("authz/allow"))
    }

    @Test
    fun `a signed input verifies with the authority of the upstream, and names the certificate of its key`() {
        val signed = SignedInput.verify(envelope(chain = listOf("leaf.pem", "intermediate.pem")), authorities)
        assertEquals("CN=leaf", signed.signer.certificateChain?.leaf?.subjectX500Principal?.name)
        val other = Trust.Authorities(certificate("other-root.pem"), SignatureAlgorithm.ES256)
        val message = assertThrows<DecisionException> { SignedInput.verify(envelope(chain = listOf("leaf.pem", "intermediate.pem")), other) }.message
        assertEquals(true, message.contains("the certificate chain of CN=leaf does not lead to a trusted authority"), message)
    }

    @Test
    fun `a tampered input or a wrong key does not verify`() {
        val parsed = Envelope.parse(envelope())
        val tampered = String(parsed.payload).replace(claim.input.hex, Sha256.of(Obj.of("user" to Str("mallory"))).hex).toByteArray()
        assertEquals(
            "no signature of the envelope verifies: the signature does not verify with the key billing-2026",
            assertThrows<DecisionException> { SignedInput.verify(Envelope(parsed.payloadType, tampered, parsed.signatures).json(), keys) }.message,
        )
        val other = Key(certificate("tls-leaf.key"), SignatureAlgorithm.ES256)
        assertEquals(
            "no signature of the envelope verifies: the signature does not verify with the key billing-2026",
            assertThrows<DecisionException> { SignedInput.verify(envelope(key = other), keys) }.message,
        )
        assertEquals(
            "no signature of the envelope verifies: the verifier has no key with the key ID payroll",
            assertThrows<DecisionException> { SignedInput.verify(envelope(keyId = "payroll"), keys) }.message,
        )
    }

    @Test
    fun `a signed input is for one input and one entrypoint`() {
        val signed = SignedInput.verify(envelope(), keys)
        val bob = Sha256.of(Obj.of("user" to Str("bob")))
        assertEquals(
            "the SHA-256 of the input is $bob, but the signed input is for the input ${claim.input}",
            assertThrows<DecisionException> { signed.checkFor(bob, Query.Entrypoint("authz/allow")) }.message,
        )
        assertEquals(
            "the signed input is for the entrypoint 'authz/allow', not for the entrypoint 'authz/admin'",
            assertThrows<DecisionException> { signed.checkFor(claim.input, Query.Entrypoint("authz/admin")) }.message,
        )
        assertEquals(
            "the signed input is for the entrypoint 'authz/allow', not for a query",
            assertThrows<DecisionException> { signed.checkFor(claim.input, Query.Text("data.authz.allow")) }.message,
        )
    }

    /** `cosign attest-blob` of cosign v2 writes a statement of version 0.1, with the name of the file as the subject. */
    @Test
    fun `a statement of version 0_1 with an other name of the subject verifies`() {
        val cosign = claim.statement().toValue().let { s ->
            Obj.of(
                "_type" to Str("https://in-toto.io/Statement/v0.1"),
                "subject" to Arr(listOf(Obj.of("name" to Str("input.json"), "digest" to Obj.of("sha256" to Str(claim.input.hex))))),
                "predicateType" to s["predicateType"]!!,
                "predicate" to s["predicate"]!!,
            )
        }
        assertEquals(claim, SignedInput.verify(envelope(cosign), keys).claim)
    }

    @Test
    fun `a statement that is not a signed input is an error`() {
        val predicate = """"predicate": {"entrypoint": "authz/allow", "timestamp": "2026-12-01T10:00:00Z", "id": "x"}"""
        val subject = """"subject": [{"name": "input", "digest": {"sha256": "ab"}}]"""
        val type = """"_type": "https://in-toto.io/Statement/v1""""
        val cases = mapOf(
            """{$type, $subject, "predicateType": "https://rego4k.dev/decision/v1", $predicate}""" to "the predicate type is not https://rego4k.dev/input/v1",
            """{$type, "subject": [], "predicateType": "https://rego4k.dev/input/v1", $predicate}""" to
                "the statement of a signed input does not have exactly one subject",
            """{$type, $subject, "predicateType": "https://rego4k.dev/input/v1", "predicate": {"timestamp": "2026-12-01T10:00:00Z", "id": "x"}}""" to
                "the predicate of the signed input has no string entrypoint",
            """{$type, $subject, "predicateType": "https://rego4k.dev/input/v1", "predicate": {"entrypoint": "a", "timestamp": "today", "id": "x"}}""" to
                "the timestamp of the signed input is not an RFC 3339 timestamp",
            """{$type, $subject, "predicateType": "https://rego4k.dev/input/v1", "predicate": {"entrypoint": "a", "timestamp": "2026-12-01T10:00:00Z", "id": ""}}""" to
                "the id of the signed input is empty",
        )
        for ((text, message) in cases) {
            assertEquals(message, assertThrows<DecisionException> { InputClaim.of(Statement.parse(text)) }.message, text)
        }
        assertEquals(
            "the payload type is not application/vnd.in-toto+json",
            assertThrows<DecisionException> { SignedInput.verify(Envelope("text/plain", ByteArray(0), emptyList()).json(), keys) }.message,
        )
    }
}

package rego4k.signing.signer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.signing.encodings.CanonicalJson
import rego4k.signing.verifier.DecisionVerifier
import rego4k.signing.verifier.Query
import rego4k.signing.verifier.Sha256
import rego4k.signing.verifier.Trust
import rego4k.signing.verifier.envelopes.Envelope
import rego4k.signing.verifier.errors.DecisionException
import rego4k.signing.verifier.inputs.InputClaim
import rego4k.signing.verifier.inputs.SignedInput
import rego4k.stdlib.stdlib
import rego4k.values.*
import java.time.Instant
import java.time.InstantSource
import rego4k.re2.Re2Engine

/**
 * A decision holds the input that an upstream signed. A verifier that trusts the decision server and the upstream
 * checks the whole chain: the upstream signed this input, and the policy gave this output for it.
 */
class SignedInputDecisionTest {
    private val timestamp = Instant.parse("2026-12-01T10:00:00Z")
    private val bundle = Bundle.of(listOf("authz/policy.rego" to "package authz\n\nallow if input.user == \"alice\"\n".toByteArray()))
    private val rego = Rego(Builtins.Pure.stdlib(Re2Engine), clock = InstantSource.fixed(timestamp))
    private val alice = Obj.of("user" to Str("alice"))
    private val allow = Query.Entrypoint("authz/allow")

    private val serverKeys = TestKeys.of(SignatureAlgorithm.ES256)
    private val upstreamKeys = TestKeys.of(SignatureAlgorithm.EdDSA)
    private val server = SigningKey("decisions", serverKeys.signing, null)
    private val upstream = InputSigner(SigningKey("billing", upstreamKeys.signing, null), InstantSource.fixed(timestamp))
    private val signer = Signing(rego, server).decision(bundle)
    private val trust = Trust.Keys(mapOf("decisions" to serverKeys.verification))
    private val upstreams = Trust.Keys(mapOf("billing" to upstreamKeys.verification))

    /** The signed input of [input] for [entrypoint], as the server verifies it. */
    private fun signedInput(input: Value = alice, entrypoint: Query.Entrypoint = allow) = SignedInput.verify(upstream.sign(entrypoint, input), upstreams)

    @Test
    fun `a verifier that trusts the upstream checks the whole chain`() {
        val signed = signer.sign(allow, alice, Obj.EMPTY, null, signedInput())
        val decision = DecisionVerifier(trust, upstreams).verify(signed.envelope)
        assertEquals(Bool.TRUE, decision.output)
        val input = decision.signedInput!!
        assertEquals("billing", input.signer.keyId)
        assertEquals(decision.input, input.claim.input)
        assertEquals(allow, input.claim.entrypoint)
        assertEquals(timestamp, input.claim.timestamp)
        decision.reproduce(bundle, rego, alice, Obj.EMPTY)
    }

    @Test
    fun `a verifier with no trust of the upstreams ignores the signed input`() {
        val signed = signer.sign(allow, alice, Obj.EMPTY, null, signedInput())
        val decision = DecisionVerifier(trust).verify(signed.envelope)
        assertEquals(Bool.TRUE, decision.output)
        assertNull(decision.signedInput)
    }

    @Test
    fun `the signer does not sign a decision for an other input or an other entrypoint`() {
        val bob = Obj.of("user" to Str("bob"))
        assertEquals(
            "the SHA-256 of the input is ${Sha256.of(alice)}, but the signed input is for the input ${Sha256.of(bob)}",
            assertThrows<DecisionException> { signer.sign(allow, alice, Obj.EMPTY, null, signedInput(bob)) }.message,
        )
        assertEquals(
            "the signed input is for the entrypoint 'authz/deny', not for the entrypoint 'authz/allow'",
            assertThrows<DecisionException> { signer.sign(allow, alice, Obj.EMPTY, null, signedInput(entrypoint = Query.Entrypoint("authz/deny"))) }.message,
        )
    }

    /** A server that does not check the signed input can sign a wrong chain. The verifier finds each fault. */
    @Test
    fun `a verifier refuses a decision whose signed input is not valid for it`() {
        val bob = Obj.of("user" to Str("bob"))
        val decision = signer.sign(allow, alice, Obj.EMPTY, null).decision
        val verifier = DecisionVerifier(trust, upstreams)
        fun refusal(signedInput: SignedInput) =
            assertThrows<DecisionException> { verifier.verify(server.sign(decision.copy(signedInput = signedInput).statement())) }.message

        assertEquals(
            "the signed input of the decision is not valid: the SHA-256 of the input is ${Sha256.of(alice)}, but the signed input is for the input ${Sha256.of(bob)}",
            refusal(signedInput(bob)),
        )
        assertEquals(
            "the signed input of the decision is not valid: the signed input is for the entrypoint 'authz/deny', not for the entrypoint 'authz/allow'",
            refusal(signedInput(entrypoint = Query.Entrypoint("authz/deny"))),
        )

        val other = InputSigner(SigningKey("billing", TestKeys.of(SignatureAlgorithm.EdDSA).signing, null)).sign(allow, alice)
        assertEquals(
            "the signed input of the decision is not valid: no signature of the envelope verifies: the signature does not verify with the key billing",
            refusal(SignedInput(signedInput().claim, Trust.Signer("billing", null), other)),
        )

        val original = Envelope.parse(signedInput().envelope)
        val later = InputClaim(Sha256.of(alice), allow, timestamp.plusSeconds(3600), "a later id").statement()
        val tampered = Envelope(original.payloadType, CanonicalJson.write(later.toValue()).toByteArray(), original.signatures).json()
        assertEquals(
            "the signed input of the decision is not valid: no signature of the envelope verifies: the signature does not verify with the key billing",
            refusal(SignedInput(signedInput().claim, Trust.Signer("billing", null), tampered)),
        )
    }
}

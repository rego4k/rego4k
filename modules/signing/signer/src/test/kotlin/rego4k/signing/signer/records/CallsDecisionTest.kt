package rego4k.signing.signer.records

import rego4k.signing.signer.Signing
import rego4k.signing.signer.SigningKey
import rego4k.signing.signer.SigningSettings
import rego4k.signing.signer.TestKeys
import rego4k.signing.signer.reproduce

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.Rego
import rego4k.builtins.Builtin
import rego4k.builtins.Builtins
import rego4k.builtins.calls.CallFilter
import rego4k.bundles.Bundle
import rego4k.re2.Re2Engine
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.signing.verifier.DecisionVerifier
import rego4k.signing.verifier.Query
import rego4k.signing.verifier.Trust
import rego4k.signing.verifier.errors.DecisionException
import rego4k.signing.verifier.inclusions.Inclusion
import rego4k.stdlib.stdlib
import rego4k.types.Type
import rego4k.values.*
import java.time.Instant
import java.time.InstantSource

/**
 * A signed decision can hold the record of the calls of impure builtins. Then it can be reproduced: a replay gives
 * each call again, and calls no builtin.
 */
class CallsDecisionTest {
    private var lookups = 0
    private val lookup = Builtin.Impure("lookup", Type.anyFunction(1), record = CallFilter.keepArgs(0)) { args -> lookups++; Bool(args[0] == Str("alice")) }
    private val rego = Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.of(lookup), clock = InstantSource.fixed(Instant.parse("2026-12-01T10:00:00Z")))
    private val bundle = Bundle.of(listOf("authz/policy.rego" to "package authz\n\nallow if lookup(input.user)\n".toByteArray()))
    private val keys = TestKeys.of(SignatureAlgorithm.ES256)
    private val verifier = DecisionVerifier(Trust.Keys(mapOf("decisions" to keys.verification)))
    private val query = Query.Entrypoint("authz/allow")
    private val alice = Value.of("user" to "alice")

    private val signing = Signing(rego, SigningKey("decisions", keys.signing, null), SigningSettings(pure = true))

    private fun signer(recordCalls: Boolean) = signing.decision(bundle) { it.copy(recordCalls = recordCalls) }

    @Test
    fun `a decision with the record of its calls reproduces itself, and calls no builtin`() {
        val decision = verifier.verify(signer(recordCalls = true).sign(query, alice, Obj.EMPTY, null, include = setOf(Inclusion.CALLS)).envelope)
        assertEquals(Bool.TRUE, decision.output)
        assertTrue(decision.calledImpureBuiltin)
        assertEquals(1, decision.included.calls!!.size)
        val before = lookups
        decision.reproduce(bundle, rego, alice, Obj.EMPTY)
        assertEquals(before, lookups)
    }

    @Test
    fun `a pure signer does not sign an impure decision without the record of its calls`() {
        assertThrows<DecisionException> { signer(recordCalls = true).sign(query, alice, Obj.EMPTY, null) }
        assertThrows<DecisionException> { signer(recordCalls = false).sign(query, alice, Obj.EMPTY, null) }
        assertThrows<IllegalArgumentException> { signer(recordCalls = false).sign(query, alice, Obj.EMPTY, null, include = setOf(Inclusion.CALLS)) }
    }

    @Test
    fun `a replay with another input fails`() {
        val decision = verifier.verify(signer(recordCalls = true).sign(query, alice, Obj.EMPTY, null, include = setOf(Inclusion.CALLS, Inclusion.INPUT)).envelope)
        val error = assertThrows<DecisionException> { decision.reproduce(bundle, rego, null, Obj.EMPTY, callFilters = mapOf("lookup" to CallFilter.keepArgs())) }
        assertTrue(error.message.contains("lookup")) { error.message }
    }
}

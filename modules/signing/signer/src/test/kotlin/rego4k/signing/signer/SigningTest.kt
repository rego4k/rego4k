package rego4k.signing.signer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.Rego
import rego4k.builtins.Builtin
import rego4k.builtins.Builtins
import rego4k.builtins.calls.CallFilter
import rego4k.bundles.Bundle
import rego4k.errors.RegoException
import rego4k.impure.stdlib
import rego4k.provided.stdlib
import rego4k.re2.Re2Engine
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.signing.verifier.DecisionVerifier
import rego4k.signing.verifier.Query
import rego4k.signing.verifier.Trust
import rego4k.signing.verifier.bundles.BundleName
import rego4k.signing.verifier.errors.DecisionException
import rego4k.signing.verifier.inclusions.Inclusion
import rego4k.stdlib.stdlib
import rego4k.types.Type
import rego4k.values.Bool
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value
import java.time.Instant
import java.time.InstantSource

/** One [Signing] wraps one [Rego], one [SigningKey] and default [SigningSettings], and signs more than one bundle. */
class SigningTest {
    private val lookup = Builtin.Impure("lookup", Type.anyFunction(1), record = CallFilter.keepArgs(0)) { args -> Bool(args[0] == Str("alice")) }
    private val rego = Rego(
        Builtins.Pure.stdlib(Re2Engine) + Builtins.Provided.stdlib + Builtins.Impure.stdlib + Builtins.of(lookup),
        clock = InstantSource.fixed(Instant.parse("2026-12-01T10:00:00Z")),
        runtime = Value.of("version" to "1.0", "env" to Value.of("SECRET" to "hidden")),
    )
    private val authz = Bundle.of(listOf("authz/policy.rego" to "package authz\n\nallow if input.user == \"alice\"\nticket := rand.intn(\"t\", 100)\ncheck if lookup(input.user)\n".toByteArray()))
    private val billing = Bundle.of(listOf("billing/policy.rego" to "package billing\n\nallow if input.amount < 100\nsecret := opa.runtime().env.SECRET\n".toByteArray()))
    private val keys = TestKeys.of(SignatureAlgorithm.ES256)
    private val key = SigningKey("decisions", keys.signing, null)
    private val verifier = DecisionVerifier(Trust.Keys(mapOf("decisions" to keys.verification)))

    @Test
    fun `one Signing creates signers for more than one bundle, with and without a bundle name`() {
        val signing = Signing(rego, key)
        val authzSigner = signing.decision(authz)
        val billingSigner = signing.decision(billing, BundleName("billing"))

        val authzDecision = verifier.verify(authzSigner.sign(Query.Entrypoint("authz/allow"), Value.of("user" to "alice"), Obj.EMPTY, null).envelope)
        val billingDecision = verifier.verify(billingSigner.sign(Query.Entrypoint("billing/allow"), Value.of("amount" to 10), Obj.EMPTY, null).envelope)
        assertEquals(Bool.TRUE, authzDecision.output)
        assertEquals(null, authzDecision.bundle)
        assertEquals(Bool.TRUE, billingDecision.output)
        assertEquals(BundleName("billing"), billingDecision.bundle)
    }

    @Test
    fun `Signing applies its default settings, and decision overrides them for one bundle`() {
        val signing = Signing(rego, key, SigningSettings(pure = true))
        val strict = signing.decision(authz)
        assertThrows<DecisionException> { strict.sign(Query.Entrypoint("authz/ticket"), Obj.EMPTY, Obj.EMPTY, null) }

        val relaxed = signing.decision(authz) { it.copy(pure = false) }
        val decision = verifier.verify(relaxed.sign(Query.Entrypoint("authz/ticket"), Obj.EMPTY, Obj.EMPTY, null).envelope)
        assertTrue(decision.calledImpureBuiltin)

        // Overriding for one signer does not change the default settings of Signing.
        assertThrows<DecisionException> { signing.decision(authz).sign(Query.Entrypoint("authz/ticket"), Obj.EMPTY, Obj.EMPTY, null) }
    }

    @Test
    fun `decision overrides callFilters and runtime settings, also with a bundle name`() {
        val signing = Signing(rego, key, SigningSettings(pure = true, recordCalls = true))
        val customFilter = signing.decision(authz) { it.copy(callFilters = mapOf("lookup" to CallFilter.keepArgs())) }
        val decision = verifier.verify(customFilter.sign(Query.Entrypoint("authz/check"), Value.of("user" to "alice"), Obj.EMPTY, null, include = setOf(Inclusion.CALLS)).envelope)
        assertEquals(Bool.TRUE, decision.output)
        assertEquals(emptyList<Value>(), decision.included.calls!!.single().args)

        assertThrows<RegoException> { signing.decision(billing, BundleName("billing")).sign(Query.Entrypoint("billing/secret"), Obj.EMPTY, Obj.EMPTY, null) }
        val named = signing.decision(billing, BundleName("billing")) { it.copy(runtimeKeys = setOf("env")) }
        val secret = verifier.verify(named.sign(Query.Entrypoint("billing/secret"), Obj.EMPTY, Obj.EMPTY, null).envelope)
        assertEquals(Str("hidden"), secret.output)
        assertEquals(BundleName("billing"), secret.bundle)
    }
}

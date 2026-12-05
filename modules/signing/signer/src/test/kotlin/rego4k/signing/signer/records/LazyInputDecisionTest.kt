package rego4k.signing.signer.records

import rego4k.signing.signer.DecisionSigner
import rego4k.signing.signer.SigningKey
import rego4k.signing.signer.TestKeys
import rego4k.signing.signer.reproduce

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.encodings.JsonWriter
import rego4k.signing.verifier.Decision
import rego4k.re2.Re2Engine
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.signing.verifier.DecisionVerifier
import rego4k.signing.verifier.Query
import rego4k.signing.verifier.Trust
import rego4k.signing.verifier.envelopes.Envelope
import rego4k.signing.verifier.errors.DecisionException
import rego4k.signing.verifier.inclusions.Inclusion
import rego4k.signing.verifier.statements.Statement
import rego4k.sources.Source
import rego4k.sources.ValueSource
import rego4k.sources.builders.FieldsSource
import rego4k.stdlib.stdlib
import rego4k.values.*
import java.time.Instant
import java.time.InstantSource

/**
 * A decision with a lazy input holds the parts of the input that the query read, and their digest is its subject. With
 * the values of the reads, it reproduces itself without the input.
 */
class LazyInputDecisionTest {
    private val rego = Rego(Builtins.Pure.stdlib(Re2Engine), clock = InstantSource.fixed(Instant.parse("2026-12-01T10:00:00Z")))
    private val bundle = Bundle.of(listOf("authz/policy.rego" to "package authz\n\nallow if { input.user in data.admins; not input.blocked }\n".toByteArray()))
    private val data = Value.of("admins" to listOf("alice"))
    private val keys = TestKeys.of(SignatureAlgorithm.ES256)
    private val signer = DecisionSigner(bundle, rego, SigningKey("decisions", keys.signing, null))
    private val verifier = DecisionVerifier(Trust.Keys(mapOf("decisions" to keys.verification)))
    private val query = Query.Entrypoint("authz/allow")
    private val input = Value.of("user" to "alice", "history" to "long")

    /** The input, with a key whose fetch fails: the query must not read it. */
    private fun lazyInput(): Source = FieldsSource(mapOf("user" to { ValueSource(Str("alice")) }, "history" to { error("the query must not fetch the history") }))

    @Test
    fun `the decision holds the reads, and their digest is its subject`() {
        val signed = signer.sign(query, lazyInput(), data, null)
        val decision = verifier.verify(signed.envelope)
        assertEquals(Bool.TRUE, decision.output)
        assertEquals(signed.decision, decision)
        val statement = Statement.of(Envelope.parse(signed.envelope))
        assertEquals(listOf("reads"), statement.subject.map { it.name })
        val reads = (statement.predicate["reads"] as Arr).items.map { (it as Obj)["path"] to (it["aspect"] as Str).value }
        assertEquals(listOf(Value.of(listOf("user")) to "value", Value.of(listOf("blocked")) to "absent"), reads)
        assertTrue(statement.predicate["reads"].toString().contains("sha256"))
        assertTrue(!statement.predicate["reads"].toString().contains("alice"))
    }

    @Test
    fun `a decision with the values of its reads reproduces itself, and one without them needs the input`() {
        val withValues = verifier.verify(signer.sign(query, lazyInput(), data, null, include = setOf(Inclusion.INPUT)).envelope)
        withValues.reproduce(bundle, rego, null, data)
        val digests = verifier.verify(signer.sign(query, lazyInput(), data, null).envelope)
        assertThrows<DecisionException> { digests.reproduce(bundle, rego, null, data) }
        digests.reproduce(bundle, rego, input, data)
        val error = assertThrows<DecisionException> { digests.reproduce(bundle, rego, Value.of("user" to "bob"), data) }
        assertTrue(error.message.contains("other parts of the input")) { error.message }
    }

    @Test
    fun `a changed value or a changed read does not verify`() {
        val envelope = signer.sign(query, lazyInput(), data, null, include = setOf(Inclusion.INPUT)).envelope
        val statement = Statement.of(Envelope.parse(envelope))
        val reads = statement.predicate["reads"] as Arr
        val changedValue = reads.items.map { read -> (read as Obj).let { if (it["value"] != null) it.with(Str("value"), Str("bob")) else it } }
        val changedPath = reads.items.map { read -> (read as Obj).with(Str("path"), Value.of(listOf("admin"))) }
        for (changed in listOf(changedValue, changedPath)) {
            val forged = Statement(statement.subject, statement.predicateType, statement.predicate.with(Str("reads"), Arr(changed)))
            assertThrows<DecisionException> { Decision.of(Statement.parse(JsonWriter.write(forged.toValue()).toString())) }
        }
    }
}

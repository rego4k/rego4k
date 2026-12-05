package rego4k.signing.signer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.signing.signer.policies.bundle
import rego4k.signing.signer.policies.policySource
import rego4k.signing.verifier.DecisionVerifier
import rego4k.signing.verifier.Query
import rego4k.signing.verifier.Sha256
import rego4k.signing.verifier.Trust
import rego4k.signing.verifier.envelopes.Envelope
import rego4k.signing.verifier.errors.DecisionException
import rego4k.signing.verifier.inclusions.IncludedValues
import rego4k.signing.verifier.inclusions.Inclusion
import rego4k.signing.verifier.inclusions.PolicySource
import rego4k.signing.verifier.statements.Statement
import rego4k.stdlib.stdlib
import rego4k.values.*
import java.time.Instant
import java.time.InstantSource
import rego4k.re2.Re2Engine

/**
 * A signed decision can include the values of the input, the data and the policy source, next to their SHA-256. A
 * verifier checks each included value against its SHA-256, and a decision with all its values reproduces itself.
 */
class IncludedValuesTest {
    private val rego = Rego(Builtins.Pure.stdlib(Re2Engine), clock = InstantSource.fixed(Instant.parse("2026-12-01T10:00:00Z")))
    private val bundle = Bundle.of(
        listOf(
            "authz/policy.rego" to "package authz\n\nallow if input.user in data.admins\n".toByteArray(),
            "data.json" to """{"admins": ["alice"]}""".toByteArray(),
            ".manifest" to """{"revision": "r1", "roots": ["authz", "admins"]}""".toByteArray(),
        ),
    )
    private val data = bundle.data(rego)
    private val alice = Obj.of("user" to Str("alice"))
    private val keys = TestKeys.of(SignatureAlgorithm.ES256)
    private val signing = Signing(rego, SigningKey("decisions", keys.signing, null))
    private val signer = signing.decision(bundle)
    private val verifier = DecisionVerifier(Trust.Keys(mapOf("decisions" to keys.verification)))
    private val all = setOf(Inclusion.INPUT, Inclusion.DATA, Inclusion.POLICY)

    private fun sign(include: Set<Inclusion>) = signer.sign(Query.Entrypoint("authz/allow"), alice, data, null, include = include)

    private fun predicate(envelope: String) = Statement.of(Envelope.parse(envelope)).predicate

    @Test
    fun `by default a decision has only the SHA-256 of each item, and the SHA-256 of the policy source`() {
        val signed = sign(emptySet())
        assertEquals(IncludedValues(), signed.decision.included)
        val predicate = predicate(signed.envelope)
        assertEquals(null, predicate["input"])
        assertEquals(Obj.of("sha256" to Str(data.let(Sha256::of).hex)), predicate["data"])
        assertEquals(Obj.of("sha256" to Str(bundle.policySource().sha256.hex)), (predicate["policy"] as Obj)["source"])
        assertEquals(bundle.policySource().sha256, verifier.verify(signed.envelope).policySource)
    }

    @Test
    fun `the policy source is the rego files and the manifest, and its SHA-256 is the SHA-256 of their canonical JSON`() {
        val source = bundle.policySource()
        assertEquals(setOf("authz/policy.rego", ".manifest"), source.files.keys)
        assertEquals(Sha256.of(JsonReader.parse(JsonWriter.write(source.json()).toString())), source.sha256)
        assertEquals(source, PolicySource.of(source.json()))
        assertEquals(null, PolicySource.of(Obj.of("a.rego" to Num(1))))
        assertEquals(bundle.modules, source.bundle().modules)
        assertEquals(bundle.manifest, source.bundle().manifest)
    }

    @Test
    fun `a decision includes the values that the signer asks for, and the verifier gives them`() {
        for (include in listOf(setOf(Inclusion.INPUT), setOf(Inclusion.DATA), setOf(Inclusion.POLICY), all)) {
            val signed = sign(include)
            val decision = verifier.verify(signed.envelope)
            assertEquals(signed.decision, decision)
            assertEquals(include, decision.included.items)
        }
        val predicate = predicate(sign(all).envelope)
        assertEquals(Obj.of("value" to alice), predicate["input"])
        assertEquals(Obj.of("sha256" to Str(Sha256.of(data).hex), "value" to data), predicate["data"])
        val source = (predicate["policy"] as Obj)["source"] as Obj
        assertEquals(Str("package authz\n\nallow if input.user in data.admins\n"), (source["files"] as Obj)["authz/policy.rego"])
    }

    @Test
    fun `a value that does not have the SHA-256 of its item fails the verification`() {
        // The test signs the changed statement again, so the signature verifies and only the SHA-256 differs.
        val statement = sign(all).decision.statement()
        val p = statement.predicate
        val policy = p["policy"] as Obj
        val changes = mapOf(
            "the SHA-256 of the included input is not the digest of the subject input" to p.with(Str("input"), Obj.of("value" to Obj.of("user" to Str("bob")))),
            "the SHA-256 of the included data is not the SHA-256 of the data" to
                p.with(Str("data"), (p["data"] as Obj).with(Str("value"), Obj.of("admins" to Arr(listOf(Str("bob")))))),
            "the SHA-256 of the included policy source is not the SHA-256 of the policy source" to
                p.with(Str("policy"), policy.with(Str("source"), (policy["source"] as Obj).with(Str("files"), Obj.of("authz/policy.rego" to Str("package authz"))))),
            "the input of the predicate has no value" to p.with(Str("input"), Obj.of("sha256" to Str(Sha256.of(alice).hex))),
            "the files of the policy source of the predicate are not an object of strings" to
                p.with(Str("policy"), policy.with(Str("source"), (policy["source"] as Obj).with(Str("files"), Arr(emptyList())))),
            "the policy of the predicate has no object source" to p.with(Str("policy"), policy.without(Str("source"))),
        )
        for ((message, changed) in changes) {
            val envelope = SigningKey("decisions", keys.signing, null).sign(Statement(statement.subject, statement.predicateType, changed))
            assertEquals(message, assertThrows<DecisionException> { verifier.verify(envelope) }.message)
        }
    }

    @Test
    fun `a decision with its input, data and policy source reproduces itself`() {
        val decision = verifier.verify(sign(all).envelope)
        decision.reproduce(null, rego, null, null)
        decision.reproduce(bundle, rego, alice, data)
    }

    @Test
    fun `reproduce needs each item that the decision does not include`() {
        val decision = verifier.verify(sign(emptySet()).envelope)
        val cases = mapOf(
            "the decision does not include the policy source, so give the bundle" to { decision.reproduce(null, rego, alice, data) },
            "the decision does not include the input, so give the input" to { decision.reproduce(bundle, rego, null, data) },
            "the decision does not include the data, so give the data" to { decision.reproduce(bundle, rego, alice, null) },
        )
        for ((message, reproduce) in cases) assertEquals(message, assertThrows<DecisionException> { reproduce() }.message)
        verifier.verify(sign(setOf(Inclusion.POLICY)).envelope).reproduce(null, rego, alice, data)
        verifier.verify(sign(setOf(Inclusion.INPUT, Inclusion.DATA)).envelope).reproduce(bundle, rego, null, null)
    }

    @Test
    fun `a decision of a bundle with a wasm module reproduces itself, though the source has no wasm module`() {
        val manifest = """{"revision": "r1", "roots": [""], "wasm": [{"entrypoint": "authz/allow", "module": "/policy.wasm"}]}"""
        val files = bundle.files().filter { (path, _) -> path != ".manifest" } + listOf(".manifest" to manifest.toByteArray(), "/policy.wasm" to ByteArray(4))
        val signer = signing.decision(Bundle.of(files))
        verifier.verify(signer.sign(Query.Entrypoint("authz/allow"), alice, data, null, include = all).envelope).reproduce(null, rego, null, null)
    }

    @Test
    fun `an included source of another policy does not reproduce the output`() {
        val decision = verifier.verify(sign(all).envelope)
        val other = PolicySource(mapOf("authz/policy.rego" to "package authz\n\nallow := false\n"))
        val e = assertThrows<DecisionException> { decision.copy(included = decision.included.copy(policySource = other)).reproduce(null, rego, null, null) }
        assertEquals("the output of the query is not the output of the decision", e.message)
    }

    @Test
    fun `the ids of the items parse from a list with commas`() {
        assertEquals(setOf(Inclusion.INPUT, Inclusion.POLICY), Inclusion.parse("policy, input"))
        assertEquals(emptySet<Inclusion>(), Inclusion.parse(""))
        assertEquals("input,data,policy", Inclusion.text(setOf(Inclusion.POLICY, Inclusion.INPUT, Inclusion.DATA)))
        val e = assertThrows<IllegalArgumentException> { Inclusion.parse("input,secrets") }
        assertEquals("'secrets' is not an item of a decision. The items are input, data, policy, calls", e.message)
    }
}

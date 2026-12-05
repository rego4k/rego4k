package rego4k.signing.signer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.builtins.contexts.ProvidedValues
import rego4k.builtins.contexts.ZoneData
import rego4k.bundles.Bundle
import rego4k.signing.verifier.*
import rego4k.signing.verifier.bundles.BundleName
import rego4k.signing.verifier.encodings.ProvidedJson
import rego4k.signing.verifier.envelopes.Envelope
import rego4k.signing.verifier.errors.DecisionException
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.impure.stdlib
import rego4k.provided.stdlib
import rego4k.stdlib.stdlib
import rego4k.values.*
import java.time.Instant
import java.time.InstantSource
import java.time.ZoneId
import rego4k.re2.Re2Engine

class DecisionTest {
    private val timestamp = Instant.parse("2026-12-01T10:00:00.123456789Z")
    private val tokyo = ZoneId.of("Asia/Tokyo")
    private val runtime = Obj.of("version" to Str("test"))
    private val rego = Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.Provided.stdlib + Builtins.Impure.stdlib, clock = InstantSource.fixed(timestamp), localZone = tokyo, runtime = runtime)
    private val bundle = Bundle.of(
        listOf(
            "authz/policy.rego" to """
                package authz

                default allow := false
                allow if input.user in data.admins

                hour := floor(time.now_ns() / 3600000000000) % 24
                paris := time.clock([time.now_ns(), "Europe/Paris"])[0]
                local := [time.clock([0, "Local"])[0], opa.runtime()]
                now_local := [time.clock([time.now_ns(), "Local"])[0], opa.runtime()]
                ticket := rand.intn("ticket", 1000)
            """.trimIndent().toByteArray(),
            "data.json" to """{"admins": ["alice"]}""".toByteArray(),
        ),
    )
    private val data = bundle.data(rego)
    private val alice = Obj.of("user" to Str("alice"))
    private val keys = TestKeys.of(SignatureAlgorithm.ES256)
    private val signer = DecisionSigner(bundle, rego, SigningKey("decisions", keys.signing, null))
    private val verifier = DecisionVerifier(Trust.Keys(mapOf("decisions" to keys.verification)))

    @ParameterizedTest
    @EnumSource(SignatureAlgorithm::class)
    fun `signs and verifies a decision with each algorithm of bundle signing`(algorithm: SignatureAlgorithm) {
        val keys = TestKeys.of(algorithm)
        val signed = DecisionSigner(bundle, rego, SigningKey("k", keys.signing, null)).sign(Query.Entrypoint("authz/allow"), alice, data, null)
        val decision = DecisionVerifier(Trust.Keys(mapOf("k" to keys.verification))).verify(signed.envelope)
        assertEquals(signed.decision, decision)
        assertEquals(Bool.TRUE, decision.output)
        decision.reproduce(bundle, rego, alice, data)
    }

    @Test
    fun `a decision has the facts that a reader needs to reproduce it`() {
        val decision = signer.sign(Query.Entrypoint("authz/allow"), alice, data, null).decision
        assertEquals(Query.Entrypoint("authz/allow"), decision.query)
        assertEquals(timestamp, decision.timestamp)
        assertEquals(ProvidedValues(), decision.provided)
        assertEquals(Sha256.of(JsonReader.parse("""{"user":"alice"}""")), decision.input)
        assertEquals(Sha256.of(JsonReader.parse("""{ "admins" : [ "alice" ] }""")), decision.data)
        assertEquals(false, decision.calledImpureBuiltin)
    }

    @Test
    fun `a decision names the principal that sent the input, and a changed principal fails the verification`() {
        val billing = Principal("https://login.example.com", "billing")
        val signed = signer.sign(Query.Entrypoint("authz/allow"), alice, data, billing)
        assertEquals(billing, verifier.verify(signed.envelope).principal)
        verifier.verify(signed.envelope).reproduce(bundle, rego, alice, data)
        assertEquals(null, verifier.verify(signer.sign(Query.Entrypoint("authz/allow"), alice, data, null).envelope).principal)
        val changes = listOf<(Obj) -> Obj>(
            { it.with(Str("principal"), Obj.of("issuer" to Str("https://login.example.com"), "subject" to Str("payroll"))) },
            { it.with(Str("principal"), Obj.of("issuer" to Str("https://other.example.com"), "subject" to Str("billing"))) },
        )
        for (change in changes) {
            val e = assertThrows<DecisionException> { verifier.verify(changed(signed, change)) }
            assertEquals("no signature of the envelope verifies: the signature does not verify with the key decisions", e.message)
        }
        val e = assertThrows<DecisionException> { verifier.verify(changed(signed) { it.with(Str("principal"), Str("billing")) }) }
        assertEquals("the principal of the predicate has no string issuer and subject", e.message)
    }

    @Test
    fun `a decision can name its bundle, and a changed name fails the verification`() {
        val billing = BundleName("billing")
        val signed = DecisionSigner(bundle, rego, SigningKey("decisions", keys.signing, null), bundleName = billing).sign(Query.Entrypoint("authz/allow"), alice, data, null)
        val decision = verifier.verify(signed.envelope)
        assertEquals(billing, decision.bundle)
        decision.reproduce(bundle, rego, alice, data)
        assertEquals(null, verifier.verify(signer.sign(Query.Entrypoint("authz/allow"), alice, data, null).envelope).bundle)
        val policy = (JsonReader.parse(String(Envelope.parse(signed.envelope).payload)) as Obj)["predicate"].let { (it as Obj)["policy"] as Obj }
        val e = assertThrows<DecisionException> { verifier.verify(changed(signed) { it.with(Str("policy"), policy.with(Str("bundle"), Str("payroll"))) }) }
        assertEquals("no signature of the envelope verifies: the signature does not verify with the key decisions", e.message)
        val invalid = assertThrows<DecisionException> { verifier.verify(changed(signed) { it.with(Str("policy"), policy.with(Str("bundle"), Str("a/b"))) }) }
        assertEquals("the bundle of the policy of the predicate is not a bundle name", invalid.message)
    }

    @Test
    fun `the output of a query text is an array with the bindings of each solution`() {
        val decision = signer.sign(Query.Text("some admin in data.admins; x := admin"), alice, data, null).decision
        assertEquals(JsonReader.parse("""[{"admin": "alice", "x": "alice"}]"""), decision.output)
        assertEquals(decision, verifier.verify(signer.sign(Query.Text("some admin in data.admins; x := admin"), alice, data, null).envelope))
    }

    @Test
    fun `an undefined output has no output in the decision`() {
        val signed = signer.sign(Query.Entrypoint("authz/missing"), alice, data, null)
        assertEquals(null, signed.decision.output)
        verifier.verify(signed.envelope).reproduce(bundle, rego, alice, data)
    }

    @Test
    fun `a decision with an other key or an unknown key ID fails the verification`() {
        val signed = signer.sign(Query.Entrypoint("authz/allow"), alice, data, null)
        val other = TestKeys.of(SignatureAlgorithm.ES256).verification
        val cases = mapOf(
            mapOf("decisions" to other) to "no signature of the envelope verifies: the signature does not verify with the key decisions",
            mapOf("other" to keys.verification) to "no signature of the envelope verifies: the verifier has no key with the key ID decisions",
        )
        for ((keys, message) in cases) {
            assertEquals(message, assertThrows<DecisionException> { DecisionVerifier(Trust.Keys(keys)).verify(signed.envelope) }.message)
        }
    }

    /** The envelope of [signed], with the predicate of its statement changed by [change]. The signature does not change. */
    private fun changed(signed: SignedDecision, change: (Obj) -> Obj): String {
        val envelope = Envelope.parse(signed.envelope)
        val statement = JsonReader.parse(String(envelope.payload)) as Obj
        val changed = statement.with(Str("predicate"), change(statement["predicate"] as Obj))
        return Envelope(envelope.payloadType, JsonWriter.write(changed).toString().toByteArray(), envelope.signatures).json()
    }

    @Test
    fun `a changed output, input, policy, data or timestamp fails the verification`() {
        val signed = signer.sign(Query.Entrypoint("authz/allow"), alice, data, null)
        val changes = listOf<(Obj) -> Obj>(
            { it.with(Str("output"), Bool.FALSE) },
            { it.with(Str("timestamp"), Str("2026-12-01T11:00:00Z")) },
            { it.with(Str("provided"), Obj.of("time" to Str("2026-12-01T11:00:00Z"))) },
            { it.with(Str("policy"), (it["policy"] as Obj).with(Str("sha256"), Str("0".repeat(64)))) },
            { it.with(Str("data"), Obj.of("sha256" to Str("0".repeat(64)))) },
            { it.with(Str("calledImpureBuiltin"), Bool.TRUE) },
        )
        for (change in changes) {
            val e = assertThrows<DecisionException> { verifier.verify(changed(signed, change)) }
            assertEquals("no signature of the envelope verifies: the signature does not verify with the key decisions", e.message)
        }
        val input = Envelope.parse(signed.envelope).let { e ->
            val statement = String(e.payload).replace(signed.decision.input.hex, Sha256.of(Obj.of("user" to Str("bob"))).hex)
            Envelope(e.payloadType, statement.toByteArray(), e.signatures).json()
        }
        assertThrows<DecisionException> { verifier.verify(input) }
    }

    @Test
    fun `the signature covers each provided value, and the verified decision gives the values that the query read`() {
        val signed = signer.sign(Query.Entrypoint("authz/now_local"), alice, data, null)
        val decision = verifier.verify(signed.envelope)
        assertEquals(ProvidedValues(timestamp, ZoneData.version, tokyo, runtime), decision.provided)
        decision.reproduce(bundle, rego, alice, data)
        // The test writes the changed payload with JsonWriter. With no change, the signature still verifies.
        assertEquals(decision, verifier.verify(changed(signed) { it }))
        val provided = ProvidedJson.write(decision.provided)
        val changes = mapOf(
            "time" to Str("2026-12-01T11:00:00Z"),
            "zoneData" to Str("2020a"),
            "localZone" to Str("Europe/Paris"),
            "runtime" to Obj.of("version" to Str("other")),
        )
        for ((name, value) in changes) {
            for (change in listOf(provided.with(Str(name), value), provided.without(Str(name)))) {
                val e = assertThrows<DecisionException> { verifier.verify(changed(signed) { it.with(Str("provided"), change) }) }
                assertEquals("no signature of the envelope verifies: the signature does not verify with the key decisions", e.message, name)
            }
        }
    }

    @Test
    fun `a decision is not reproduced with an other input, policy or data`() {
        val decision = verifier.verify(signer.sign(Query.Entrypoint("authz/allow"), alice, data, null).envelope)
        val other = Bundle.of(bundle.files().map { (path, content) -> path to String(content).replace("\"alice\"", "\"bob\"").toByteArray() })
        val cases = mapOf(
            "the input is not the input of the decision" to { decision.reproduce(bundle, rego, Obj.of("user" to Str("bob")), data) },
            "the bundle is not the policy of the decision" to { decision.reproduce(other, rego, alice, data) },
            "the data is not the data of the decision" to { decision.reproduce(bundle, rego, alice, other.data(rego)) },
        )
        for ((message, reproduce) in cases) assertEquals(message, assertThrows<DecisionException> { reproduce() }.message)
    }

    @Test
    fun `a decision is reproduced at its timestamp, and a different output fails`() {
        val decision = signer.sign(Query.Entrypoint("authz/hour"), alice, data, null).decision
        assertEquals(Num(10), decision.output)
        val later = Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.Provided.stdlib + Builtins.Impure.stdlib, clock = InstantSource.fixed(timestamp.plusSeconds(3600)))
        decision.reproduce(bundle, later, alice, data)
        val e = assertThrows<DecisionException> { decision.copy(provided = ProvidedValues(time = timestamp.plusSeconds(3600))).reproduce(bundle, rego, alice, data) }
        assertEquals("the output of the query is not the output of the decision", e.message)
    }

    @Test
    fun `a decision records each provided value that the query read`() {
        val hour = verifier.verify(signer.sign(Query.Entrypoint("authz/hour"), alice, data, null).envelope)
        assertEquals(ProvidedValues(time = timestamp), hour.provided)
        val paris = verifier.verify(signer.sign(Query.Entrypoint("authz/paris"), alice, data, null).envelope)
        assertEquals(ProvidedValues(time = timestamp, zoneData = ZoneData.version), paris.provided)
        val local = verifier.verify(signer.sign(Query.Entrypoint("authz/local"), alice, data, null).envelope)
        assertEquals(ProvidedValues(zoneData = ZoneData.version, localZone = tokyo, runtime = runtime), local.provided)
        assertEquals(Arr(listOf(Num(9), runtime)), local.output)
    }

    @Test
    fun `reproduce gives the recorded local zone and runtime again`() {
        val decision = signer.sign(Query.Entrypoint("authz/local"), alice, data, null).decision
        decision.reproduce(bundle, Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.Provided.stdlib + Builtins.Impure.stdlib, localZone = ZoneId.of("UTC")), alice, data)
    }

    @Test
    fun `reproduce refuses a decision that read other time zone data`() {
        val decision = signer.sign(Query.Entrypoint("authz/paris"), alice, data, null).decision
        val old = decision.copy(provided = decision.provided.copy(zoneData = "2020a"))
        val e = assertThrows<DecisionException> { old.reproduce(bundle, rego, alice, data) }
        assertEquals("the query read the time zone data 2020a, but this JVM has the time zone data ${ZoneData.version}", e.message)
    }

    @Test
    fun `reproduce refuses a query that reads other provided values`() {
        val decision = signer.sign(Query.Entrypoint("authz/allow"), alice, data, null).decision
        val e = assertThrows<DecisionException> { decision.copy(provided = ProvidedValues(time = timestamp)).reproduce(bundle, rego, alice, data) }
        assertEquals("the query read other provided values when it was evaluated again", e.message)
    }

    @Test
    fun `an impure query is marked, a pure signer does not sign it, and it cannot be reproduced`() {
        val decision = verifier.verify(signer.sign(Query.Entrypoint("authz/ticket"), alice, data, null).envelope)
        assertEquals(true, decision.calledImpureBuiltin)
        val e = assertThrows<DecisionException> { decision.reproduce(bundle, rego, alice, data) }
        assertEquals("the query called an impure builtin, and the decision has no record of the calls, so its output cannot be reproduced", e.message)
        val pure = DecisionSigner(bundle, rego, SigningKey("decisions", keys.signing, null), pure = true)
        val refused = assertThrows<DecisionException> { pure.sign(Query.Entrypoint("authz/ticket"), alice, data, null) }
        assertEquals("the query called an impure builtin, and a pure signer signs its decision only with a complete record of the calls", refused.message)
        assertEquals(false, pure.sign(Query.Entrypoint("authz/allow"), alice, data, null).decision.calledImpureBuiltin)
    }
}

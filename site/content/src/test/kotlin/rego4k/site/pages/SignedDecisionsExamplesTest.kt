package rego4k.site.pages

import com.fasterxml.jackson.databind.JsonNode
import org.http4k.format.Jackson
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.provided.provided
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.signing.signer.DecisionSigner
import rego4k.signing.signer.SigningKey
import rego4k.signing.signer.reproduce
import rego4k.signing.verifier.DecisionVerifier
import rego4k.signing.verifier.Key
import rego4k.signing.verifier.Principal
import rego4k.signing.verifier.Query
import rego4k.signing.verifier.Trust
import rego4k.signing.verifier.bundles.BundleName
import rego4k.stdlib.stdlib
import rego4k.values.Bool
import rego4k.values.Obj
import rego4k.values.Str
import java.io.File
import java.time.Instant
import java.time.InstantSource
import java.util.Base64

/**
 * The examples of the pages "Signed decisions" (`pages/signed-decisions.md`) and "The format of a signed decision"
 * (`pages/decision/v1.md`). The keys and the certificates are the test certificates of `rego4k-signing-verifier`.
 */
class SignedDecisionsExamplesTest {
    private val certificates = File("../../modules/signing/verifier/src/test/kotlin/rego4k/signing/verifier/certificates")
    private val privateKey = certificates.resolve("leaf.key").readText()
    private val certificateChain = certificates.resolve("leaf.pem").readText() + certificates.resolve("intermediate.pem").readText()
    private val authorityCertificate = certificates.resolve("root.pem").readText()

    /** The test certificates are valid from 2026 to 2036. */
    private val rego = Rego(Builtins.stdlib + Builtins.provided, clock = InstantSource.fixed(Instant.parse("2026-12-01T10:00:00Z")))
    private val bundle = Bundle.of(
        listOf("authz/policy.rego" to "package authz\n\nallow if time.clock([time.now_ns(), \"Europe/London\"])[0] >= 8\n".toByteArray()),
    )
    private val input = Obj.of("user" to Str("alice"))
    private val data = Obj.EMPTY
    private val issuer = "https://login.example.com"
    private val subject = "billing"

    @Test
    fun `a decision is signed, verified and reproduced`() {
        // example sign-and-verify
        val key = SigningKey("decisions-2026", Key(privateKey, SignatureAlgorithm.ES256), certificateChain)
        val signed = DecisionSigner(bundle, rego, key).sign(Query.Entrypoint("authz/allow"), input, data, Principal(issuer, subject))
        val decision = DecisionVerifier(Trust.Authorities(authorityCertificate, SignatureAlgorithm.ES256)).verify(signed.envelope)
        decision.reproduce(bundle, rego, input, data)      // evaluates the query again with the provided values of the decision
        // example end
        assertEquals(Bool.TRUE, decision.output)
        assertEquals(Principal(issuer, subject), decision.principal)
    }

    @Test
    fun `the statement on the page has the fields of a signed decision`() {
        val page = """
            // example decision-v1-statement
            {
              "_type": "https://in-toto.io/Statement/v1",
              "subject": [{"name": "input", "digest": {"sha256": "5e8f..."}}],
              "predicateType": "https://rego4k.dev/decision/v1",
              "predicate": {
                "entrypoint": "authz/allow",
                "output": true,
                "timestamp": "2026-12-01T10:00:00.123456789Z",
                "provided": {"time": "2026-12-01T10:00:00.123456789Z", "zoneData": "2026e"},
                "policy": {"sha256": "9a1c...", "bundle": "billing"},
                "data": {"sha256": "4413..."},
                "principal": {"issuer": "https://login.example.com", "subject": "billing"},
                "rego4kVersion": "0.1.0-SNAPSHOT",
                "calledImpureBuiltin": false
              }
            }
            // example end
        """.lines().filter { !it.trim().startsWith("//") }.joinToString("\n")
        val key = SigningKey("decisions-2026", Key(privateKey, SignatureAlgorithm.ES256), certificateChain)
        val signed = DecisionSigner(bundle, rego, key, bundleName = BundleName("billing"))
            .sign(Query.Entrypoint("authz/allow"), input, data, Principal(issuer, subject))
        val payload = Jackson.parse(String(Base64.getDecoder().decode(Jackson.parse(signed.envelope)["payload"].asText())))
        assertEquals(fields(Jackson.parse(page)), fields(payload))
        assertEquals(Jackson.parse(page)["predicateType"], payload["predicateType"])
    }

    /** The path of each field of [node], for example `predicate.policy.bundle`. */
    private fun fields(node: JsonNode, path: String = ""): Set<String> = when {
        node.isObject -> node.properties().flatMap { (name, value) -> setOf("$path$name") + fields(value, "$path$name.") }.toSet()
        node.isArray -> node.flatMap { fields(it, path) }.toSet()
        else -> emptySet()
    }
}

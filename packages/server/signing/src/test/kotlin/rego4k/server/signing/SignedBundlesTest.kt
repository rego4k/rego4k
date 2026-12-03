package rego4k.server.signing

import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Status.Companion.NOT_FOUND
import org.http4k.core.Status.Companion.OK
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import rego4k.bundles.Bundle
import rego4k.bundles.hashing.RevisionHashTreatment
import rego4k.bundles.hashing.hash
import rego4k.signing.verifier.DecisionVerifier
import rego4k.signing.verifier.Trust
import rego4k.signing.verifier.bundles.BundleName
import rego4k.signing.verifier.encodings.ProvidedJson
import rego4k.encodings.JsonReader
import rego4k.server.bundles.HostedBundles
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.values.*
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

/** Each hosted bundle has signed decisions, and a signed decision names its bundle. */
class SignedBundlesTest {
    private val verifier = DecisionVerifier(Trust.Authorities(SigningServers.certificate("root.pem"), SignatureAlgorithm.ES256))
    private val billing = BundleName("billing")

    private fun post(path: String, body: String) = Request(POST, path).header("Authorization", "Bearer alice").body(body)

    private fun bundles(dir: Path): HostedBundles {
        dir.resolve("billing").createDirectories().resolve("policy.rego").writeText("package billing\n\nallow := input.amount < 100\n")
        return SigningServers.bundles(mapOf(billing to { Bundle.read(dir) }))
    }

    @Test
    fun `a signed decision names its bundle, with the hash of the bundle`(@TempDir dir: Path) {
        val server = SigningServers.server(bundles(dir))
        val response = server(post("/bundles/billing/v1/signed/data/billing/allow", """{"input": {"amount": 5}}"""))
        assertEquals(OK, response.status)
        val decision = verifier.verify(response.bodyString())
        assertEquals(billing, decision.bundle)
        assertEquals(Bundle.read(dir).hash(RevisionHashTreatment.INCLUDED).hex, decision.policy.hex)
        assertEquals(Bool.TRUE, decision.output)
        assertEquals(HostedBundles.DEFAULT, verifier.verify(server(post("/v1/signed/data/authz/allow", """{"input": {"user": "alice"}}""")).bodyString()).bundle)
        assertEquals(NOT_FOUND, server(post("/bundles/payroll/v1/signed/data/x", """{"input": {}}""")).status)
    }

    @Test
    fun `after a reload, a signed decision has the policy of the new bundle`(@TempDir dir: Path) {
        val bundles = bundles(dir)
        val server = SigningServers.server(bundles)
        val request = post("/bundles/billing/v1/signed/data/billing/allow", """{"input": {"amount": 500}}""")
        assertEquals(Bool.FALSE, verifier.verify(server(request).bodyString()).output)
        dir.resolve("billing/policy.rego").writeText("package billing\n\nallow := input.amount < 1000\n")
        bundles.reload(billing)
        val decision = verifier.verify(server(request).bodyString())
        assertEquals(Bool.TRUE, decision.output)
        assertEquals(Bundle.read(dir).hash(RevisionHashTreatment.INCLUDED).hex, decision.policy.hex)
    }

    @Test
    fun `the plain API gives the provided values of the signed decision`() {
        val server = SigningServers.server()
        val signed = verifier.verify(server(post("/v1/signed/data/authz/epoch_date", """{"input": {"user": "alice"}}""")).bodyString())
        val plain = JsonReader.parse(server(post("/v1/data/authz/epoch_date?provided=true", """{"input": {"user": "alice"}}""")).bodyString()) as Obj
        assertEquals(ProvidedJson.write(signed.provided), plain["provided"])
    }

    @Test
    fun `the OpenAPI description has the signed routes with the DSSE envelope and OPA's errors`() {
        val description = SigningServers.server()(Request(GET, "/openapi.json").header("Authorization", "Bearer alice"))
        val paths = (JsonReader.parse(description.bodyString()) as Obj)["paths"] as Obj
        for (path in listOf("/v1/signed/data", "/v1/signed/data/{path}", "/bundles/{name}/v1/signed/data", "/bundles/{name}/v1/signed/data/{path}")) {
            assertEquals(true, Str(path) in paths.keys, path)
        }
        val responses = ((paths["/v1/signed/data/{path}"] as Obj)["post"] as Obj)["responses"] as Obj
        assertEquals(Str("application/vnd.in-toto+json"), example(responses, "200")["payloadType"])
        assertEquals(Str("invalid_parameter"), example(responses, "400")["code"])
        assertEquals(Str("internal_error"), example(responses, "500")["code"])
    }

    /** The example of the JSON body of the response with the [status] in [responses]. */
    private fun example(responses: Obj, status: String): Obj =
        ((((responses[status] as Obj)["content"] as Obj)["application/json"] as Obj)["example"]) as Obj
}

package rego4k.server

import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Status.Companion.NOT_FOUND
import org.http4k.core.Status.Companion.OK
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.bundles.hashing.RevisionHashTreatment
import rego4k.bundles.hashing.hash
import rego4k.caches.RegoCache
import rego4k.decisions.DecisionVerifier
import rego4k.decisions.Trust
import rego4k.decisions.bundles.BundleName
import rego4k.encodings.JsonReader
import rego4k.errors.RegoException
import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.stdlib.stdlib
import rego4k.values.*
import java.nio.file.Path
import java.time.InstantSource
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

/** The server hosts a default bundle at OPA's paths, and other bundles under `/bundles/{name}`. */
class BundlesTest {
    private val verifier = DecisionVerifier(Trust.Authorities(TestServers.certificate("root.pem"), SignatureAlgorithm.ES256))
    private val billing = BundleName("billing")

    /** A server with the bundle of the tests as the default, and a bundle `billing` in [dir]. */
    private fun server(dir: Path): DecisionServer {
        val policy = dir.resolve("billing").createDirectories().resolve("policy.rego")
        policy.writeText("package billing\n\nallow := input.amount < 100\n")
        dir.resolve(".manifest").writeText("""{"revision": "r7"}""")
        val rego = Rego(Builtins.stdlib + Builtins.provided + Builtins.impure, timestamps = InstantSource.fixed(TestServers.timestamp), cache = RegoCache())
        return DecisionServer(
            { Bundle.read(TestServers.bundle) }, rego, TestServers.signingKey(), TestServers.authentication,
            bundles = mapOf(billing to { Bundle.read(dir) }),
        )
    }

    private fun post(path: String, body: String) = Request(POST, path).header("Authorization", "Bearer alice").body(body)

    @Test
    fun `each bundle has OPA's API under its name, and the default bundle has OPA's paths`(@TempDir dir: Path) {
        val server = server(dir)
        assertEquals("""{"result":true}""", server(post("/bundles/billing/v1/data/billing/allow", """{"input": {"amount": 5}}""")).bodyString())
        assertEquals("""{"result":true}""", server(post("/v1/data/authz/allow", """{"input": {"user": "alice"}}""")).bodyString())
        assertEquals("""{"result":true}""", server(post("/bundles/default/v1/data/authz/allow", """{"input": {"user": "alice"}}""")).bodyString())
        assertEquals("""{}""", server(post("/bundles/billing/v1/data/authz/allow", """{"input": {"user": "alice"}}""")).bodyString())
        assertEquals("""{"result":[{"x":false}]}""", server(post("/bundles/billing/v1/query", """{"query": "x := data.billing.allow", "input": {"amount": 500}}""")).bodyString())
    }

    @Test
    fun `a bundle that the server does not have gives 404, and a name that is not valid matches no route`(@TempDir dir: Path) {
        val server = server(dir)
        val response = server(post("/bundles/payroll/v1/data/x", """{"input": {}}"""))
        assertEquals(NOT_FOUND, response.status)
        assertEquals(JsonReader.parse("""{"code": "resource_not_found", "message": "the server has no bundle payroll"}"""), JsonReader.parse(response.bodyString()))
        assertEquals(NOT_FOUND, server(post("/bundles/.hidden/v1/data/x", """{"input": {}}""")).status)
    }

    @Test
    fun `a signed decision names its bundle, with the hash of the bundle`(@TempDir dir: Path) {
        val server = server(dir)
        val response = server(post("/bundles/billing/v1/signed/data/billing/allow", """{"input": {"amount": 5}}"""))
        assertEquals(OK, response.status)
        val decision = verifier.verify(response.bodyString())
        assertEquals(billing, decision.bundle)
        assertEquals(Bundle.read(dir).hash(RevisionHashTreatment.INCLUDED).hex, decision.policy.hex)
        assertEquals(Bool.TRUE, decision.output)
        assertEquals(DecisionServer.DEFAULT_BUNDLE, verifier.verify(server(post("/v1/signed/data/authz/allow", """{"input": {"user": "alice"}}""")).bodyString()).bundle)
    }

    @Test
    fun `the server lists its bundles with the revision and the hash of each`(@TempDir dir: Path) {
        val server = server(dir)
        val response = server(Request(GET, "/bundles").header("Authorization", "Bearer alice"))
        assertEquals(
            JsonReader.parse(
                """{"bundles": [
                    {"name": "default", "sha256": "${Bundle.read(TestServers.bundle).hash(RevisionHashTreatment.INCLUDED).hex}"},
                    {"name": "billing", "revision": "r7", "sha256": "${Bundle.read(dir).hash(RevisionHashTreatment.INCLUDED).hex}"}]}""",
            ),
            JsonReader.parse(response.bodyString()),
        )
    }

    @Test
    fun `each bundle reloads on its own, and a bundle that fails keeps its policy`(@TempDir dir: Path) {
        val server = server(dir)
        val request = post("/bundles/billing/v1/data/billing/allow", """{"input": {"amount": 500}}""")
        assertEquals("""{"result":false}""", server(request).bodyString())
        dir.resolve("billing/policy.rego").writeText("package billing\n\nallow := input.amount < 1000\n")
        server.reload()
        assertEquals("""{"result":false}""", server(request).bodyString())
        server.reload(billing)
        assertEquals("""{"result":true}""", server(request).bodyString())

        dir.resolve("billing/policy.rego").writeText("package billing\n\nallow := \n")
        assertThrows<RegoException> { server.reload(billing) }
        assertEquals("""{"result":true}""", server(request).bodyString())
        server.reload()
        assertEquals("""{"result":true}""", server(post("/v1/data/authz/allow", """{"input": {"user": "alice"}}""")).bodyString())
        assertThrows<IllegalArgumentException> { server.reload(BundleName("payroll")) }
    }

    @Test
    fun `the default bundle has its own name`() {
        assertThrows<IllegalArgumentException> {
            DecisionServer({ Bundle.read(TestServers.bundle) }, Rego(Builtins.stdlib), TestServers.signingKey(), TestServers.authentication, bundles = mapOf(DecisionServer.DEFAULT_BUNDLE to { Bundle.read(TestServers.bundle) }))
        }
    }
}

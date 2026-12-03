package rego4k.server

import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Status.Companion.NOT_FOUND
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import rego4k.bundles.Bundle
import rego4k.bundles.hashing.RevisionHashTreatment
import rego4k.bundles.hashing.hash
import rego4k.signing.verifier.bundles.BundleName
import rego4k.encodings.JsonReader
import rego4k.errors.RegoException
import rego4k.server.bundles.HostedBundles
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

/** The server hosts a default bundle at OPA's paths, and other bundles under `/bundles/{name}`. */
class BundlesTest {
    private val billing = BundleName("billing")

    /** A bundles with the bundle of the tests as the default, and a bundle `billing` in [dir]. */
    private fun bundles(dir: Path): HostedBundles {
        val policy = dir.resolve("billing").createDirectories().resolve("policy.rego")
        policy.writeText("package billing\n\nallow := input.amount < 100\n")
        dir.resolve(".manifest").writeText("""{"revision": "r7"}""")
        return HostedBundles(TestServers.rego(), { Bundle.read(TestServers.bundle) }, mapOf(billing to { Bundle.read(dir) }))
    }

    private fun post(path: String, body: String) = Request(POST, path).header("Authorization", "Bearer alice").body(body)

    @Test
    fun `each bundle has OPA's API under its name, and the default bundle has OPA's paths`(@TempDir dir: Path) {
        val server = TestServers.server(bundles(dir))
        assertEquals("""{"result":true}""", server(post("/bundles/billing/v1/data/billing/allow", """{"input": {"amount": 5}}""")).bodyString())
        assertEquals("""{"result":true}""", server(post("/v1/data/authz/allow", """{"input": {"user": "alice"}}""")).bodyString())
        assertEquals("""{"result":true}""", server(post("/bundles/default/v1/data/authz/allow", """{"input": {"user": "alice"}}""")).bodyString())
        assertEquals("""{}""", server(post("/bundles/billing/v1/data/authz/allow", """{"input": {"user": "alice"}}""")).bodyString())
        assertEquals("""{"result":[{"x":false}]}""", server(post("/bundles/billing/v1/query", """{"query": "x := data.billing.allow", "input": {"amount": 500}}""")).bodyString())
    }

    @Test
    fun `a bundle that the server does not have gives 404, and a name that is not valid matches no route`(@TempDir dir: Path) {
        val server = TestServers.server(bundles(dir))
        val response = server(post("/bundles/payroll/v1/data/x", """{"input": {}}"""))
        assertEquals(NOT_FOUND, response.status)
        assertEquals(JsonReader.parse("""{"code": "resource_not_found", "message": "the server has no bundle payroll"}"""), JsonReader.parse(response.bodyString()))
        assertEquals(NOT_FOUND, server(post("/bundles/.hidden/v1/data/x", """{"input": {}}""")).status)
    }

    @Test
    fun `the server lists its bundles with the revision and the hash of each`(@TempDir dir: Path) {
        val server = TestServers.server(bundles(dir))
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
        val bundles = bundles(dir)
        val server = TestServers.server(bundles)
        val request = post("/bundles/billing/v1/data/billing/allow", """{"input": {"amount": 500}}""")
        assertEquals("""{"result":false}""", server(request).bodyString())
        dir.resolve("billing/policy.rego").writeText("package billing\n\nallow := input.amount < 1000\n")
        bundles.reload()
        assertEquals("""{"result":false}""", server(request).bodyString())
        bundles.reload(billing)
        assertEquals("""{"result":true}""", server(request).bodyString())

        dir.resolve("billing/policy.rego").writeText("package billing\n\nallow := \n")
        assertThrows<RegoException> { bundles.reload(billing) }
        assertEquals("""{"result":true}""", server(request).bodyString())
        bundles.reload()
        assertEquals("""{"result":true}""", server(post("/v1/data/authz/allow", """{"input": {"user": "alice"}}""")).bodyString())
        assertThrows<IllegalArgumentException> { bundles.reload(BundleName("payroll")) }
    }

    @Test
    fun `the default bundle has its own name`() {
        assertThrows<IllegalArgumentException> {
            HostedBundles(TestServers.rego(), { Bundle.read(TestServers.bundle) }, mapOf(HostedBundles.DEFAULT to { Bundle.read(TestServers.bundle) }))
        }
    }
}

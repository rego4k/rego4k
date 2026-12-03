package rego4k.examples.docs.server

import org.http4k.core.Filter
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.NoOp
import org.http4k.core.Request
import org.http4k.core.Status.Companion.OK
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.examples.policies
import java.util.concurrent.Executors

/** The programs of the docs page "The decision server" (`site/content/pages/docs/server.md`). */
class ServersTest {
    private val viewerReads = """{"input": {"method": "GET", "user": {"roles": ["viewer"]}}}"""

    @Test
    fun `the server hosts the default bundle and the bundle billing, and its modules answer`() {
        val scheduler = Executors.newSingleThreadScheduledExecutor()
        try {
            val errors = mutableListOf<String>()
            val bundles = hostedBundles(policies, policies, scheduler) { errors += it }
            val server = decisionServer(bundles, Filter.NoOp)
            assertEquals("""{"result":true}""", server(Request(POST, "/v1/data/authz/allow").body(viewerReads)).bodyString().replace(Regex("\\s"), ""))
            assertEquals("""{"result":true}""", server(Request(POST, "/bundles/billing/v1/data/authz/allow").body(viewerReads)).bodyString().replace(Regex("\\s"), ""))
            assertEquals(OK, server(Request(GET, "/openapi")).status)
            assertTrue("/v1/shaking" in server(Request(GET, "/openapi.json")).bodyString())
            assertEquals(emptyList<String>(), errors)
        } finally {
            scheduler.shutdownNow()
        }
    }
}

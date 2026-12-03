package rego4k.site.pages

import org.http4k.core.HttpHandler
import org.http4k.core.Method.GET
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.routing.bind
import org.http4k.routing.routes
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtins
import rego4k.httpsend.httpSend
import rego4k.stdlib.stdlib
import rego4k.values.Str

/** The examples of the page "Why rego4k" (`pages/why.md`) that the home page does not run. */
class WhyExamplesTest {
    @Test
    fun `a policy that calls http send asks a handler in memory`() {
        // example http-send-in-memory
        val staffDirectory: HttpHandler = routes(
            "/staff/{id}" bind GET to { Response(OK).header("Content-Type", "application/json").body("""{"manager": "bob"}""") },
        )
        val rego = Rego(Builtins.stdlib + Builtins.httpSend(staffDirectory))
        // example end
        val policy = rego.compile(
            mapOf(RegoFileName("staff.rego") to RegoFile("package staff\n\nmanager := http.send({\"method\": \"GET\", \"url\": \"https://directory/staff/alice\"}).body.manager\n")),
        )
        assertEquals(Str("bob"), policy.eval("data.staff.manager"))
    }
}

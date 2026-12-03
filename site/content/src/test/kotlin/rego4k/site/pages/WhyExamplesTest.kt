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
import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.Str

/** The examples of the page "Why rego4k" (`pages/why.md`) that the home page does not run. */
class WhyExamplesTest {
    @Test
    fun `a partial evaluation gives the conditions on the unknown document`() {
        val policy = Rego(Builtins.stdlib).compile(mapOf(RegoFileName("example.rego") to RegoFile(DATA_FILTERING)))
        // example partial-evaluation
        val result = policy.partial(
            "data.example.allow == true",
            input = Obj.of("user" to Str("alice"), "method" to Str("GET")),
            unknowns = listOf("input.document"),
        )
        val queries = result.queriesJson()
        val support = result.supportJson()
        // example end
        assertEquals(2, queries.size)
        assertEquals(Str("owner"), (((((queries[0] as Arr).items[0] as Obj)["terms"] as Arr).items[2] as Obj)["value"] as Arr).items[2].let { (it as Obj)["value"] })
        assertEquals(emptyList<Any>(), support)
    }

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

    private companion object {
        /** The data-filtering example of OPA's documentation: the owner or a public document. */
        const val DATA_FILTERING = """package example

allow if {
	input.method == "GET"
	input.document.owner == input.user
}

allow if {
	input.method == "GET"
	input.document.public == true
}
"""
    }
}

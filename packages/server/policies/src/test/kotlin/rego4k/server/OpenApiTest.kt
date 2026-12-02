package rego4k.server

import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Status.Companion.OK
import org.http4k.core.Status.Companion.UNAUTHORIZED
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.encodings.JsonReader
import rego4k.values.*

/** The routes of the server are an http4k contract, and `GET /openapi.json` is its OpenAPI description. */
class OpenApiTest {
    private val server = TestServers.server()

    private fun authenticated(request: Request) = request.header("Authorization", "Bearer alice")

    @Test
    fun `the description has each route with its bodies, the DSSE envelope and OPA's errors`() {
        val response = server(authenticated(Request(GET, "/openapi.json")))
        assertEquals(OK, response.status)
        val paths = (JsonReader.parse(response.bodyString()) as Obj)["paths"] as Obj
        assertEquals(
            listOf(
                "/health", "/bundles", "/v1/data", "/v1/data/{path}", "/v1/query", "/v1/signed/data", "/v1/signed/data/{path}",
                "/bundles/{name}/v1/data", "/bundles/{name}/v1/data/{path}", "/bundles/{name}/v1/query",
                "/bundles/{name}/v1/signed/data", "/bundles/{name}/v1/signed/data/{path}",
            ).map(::Str).toSet(),
            paths.keys.toSet(),
        )
        val signed = (paths["/v1/signed/data/{path}"] as Obj)["post"] as Obj
        val responses = signed["responses"] as Obj
        assertEquals(Str("application/vnd.in-toto+json"), example(responses, "200")["payloadType"])
        assertEquals(Str("invalid_parameter"), example(responses, "400")["code"])
        assertEquals(Str("internal_error"), example(responses, "500")["code"])
        val body = ((signed["requestBody"] as Obj)["content"] as Obj)["application/json"] as Obj
        assertEquals(Obj.of("input" to Obj.of("user" to Str("alice"))), body["example"])
    }

    @Test
    fun `the Data API and the Query API have the boolean parameter provided`() {
        val paths = (JsonReader.parse(server(authenticated(Request(GET, "/openapi.json"))).bodyString()) as Obj)["paths"] as Obj
        for (path in listOf("/v1/data/{path}", "/v1/query", "/bundles/{name}/v1/query")) {
            val parameters = ((paths[path] as Obj)["post"] as Obj)["parameters"] as Arr
            val provided = parameters.items.single { (it as Obj)["name"] == Str("provided") } as Obj
            assertEquals(Str("query"), provided["in"])
            assertEquals(Bool.FALSE, provided["required"])
            // OPA reads each value of a repeated parameter, so the parameter is an array.
            assertEquals(Obj.of("type" to Str("array"), "items" to Obj.of("type" to Str("boolean"))), provided["schema"])
        }
    }

    @Test
    fun `the authentication filter also wraps the description`() {
        assertEquals(UNAUTHORIZED, server(Request(GET, "/openapi.json")).status)
    }

    @Test
    fun `the path of a document can have its parts in one segment, as the description gives it`() {
        val body = """{"input": {"user": "alice"}}"""
        for (path in listOf("/v1/data/authz%2Fallow", "/v1/data/authz/allow", "/bundles/default/v1/data/authz%2Fallow", "/bundles/default/v1/data/authz/allow")) {
            assertEquals("""{"result":true}""", server(authenticated(Request(POST, path).body(body))).bodyString())
        }
    }

    /** The example of the JSON body of the response with the [status] in [responses]. */
    private fun example(responses: Obj, status: String): Obj =
        ((((responses[status] as Obj)["content"] as Obj)["application/json"] as Obj)["example"]) as Obj
}

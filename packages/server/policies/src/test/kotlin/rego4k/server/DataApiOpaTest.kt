package rego4k.server

import org.http4k.client.JavaHttpClient
import org.http4k.core.HttpHandler
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.TestInstance
import rego4k.encodings.JsonReader
import rego4k.values.*
import java.io.File
import java.net.ServerSocket
import java.net.Socket

/**
 * The server gives the same responses as OPA's server for the same bundle and the same requests: the Data API, the
 * Query API and the health check. The test runs `opa run --server` with the bundle of the tests. It needs the opa
 * binary in `OPA_BIN` or in `.bench-tools/opa`. Without it, the test does not run.
 *
 * OPA ignores a query parameter that it does not know, and so does the server. The server reads `provided` as OPA
 * reads a boolean parameter. Thus `provided=false` and `provided=yes` give OPA's response.
 *
 * For an error, the test compares the status, the code, the message and the codes of the errors of Rego. The messages
 * and the locations of the errors of Rego can differ, for example in the name of the file.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DataApiOpaTest {
    private val opaBinary = File(System.getenv("OPA_BIN") ?: "../../../.bench-tools/opa")
    private var opa: Process? = null
    private lateinit var opaClient: HttpHandler
    private val rego4k = TestServers.server()

    private val requests = listOf(
        Request(GET, "/health"),
        Request(POST, "/v1/data/authz/allow").body("""{"input": {"user": "alice"}}"""),
        Request(POST, "/v1/data/authz/allow").body("""{"input": {"user": "carol"}}"""),
        Request(POST, "/v1/data/authz/allow"),
        Request(POST, "/v1/data/authz/allow").body("  "),
        Request(POST, "/v1/data/authz/allow").body("null"),
        Request(POST, "/v1/data/authz/allow").body("""{"input": null}"""),
        Request(POST, "/v1/data/authz/allow").body("{}"),
        Request(POST, "/v1/data/authz/allow").body("""{"input": {"user": "alice"}} trailing text"""),
        Request(POST, "/v1/data/authz/missing").body("""{"input": {}}"""),
        Request(POST, "/v1/data/authz/users").body("""{"input": {}}"""),
        Request(POST, "/v1/data/authz").body("""{"input": {"user": "bob"}}"""),
        Request(POST, "/v1/data").body("""{"input": {"user": "bob"}}"""),
        Request(POST, "/v1/data/authz/fail").body("""{"input": {"divide": true}}"""),
        Request(POST, "/v1/data/authz/conflict").body("""{"input": {"x": true}}"""),
        Request(POST, "/v1/data/authz/allow").body("{bad"),
        Request(POST, "/v1/data/authz/allow").body("""{"input":"""),
        Request(POST, "/v1/data/authz/allow").body("[1]"),
        Request(POST, "/v1/data/authz/allow").body("\"s\""),
        Request(POST, "/v1/data/authz/allow").body("1"),
        Request(POST, "/v1/data/authz/allow").body("true"),
        Request(POST, "/v1/data/authz/allow?unknown=x").body("""{"input": {"user": "alice"}}"""),
        Request(POST, "/v1/data/authz/allow?provided=false").body("""{"input": {"user": "alice"}}"""),
        Request(POST, "/v1/data/authz/allow?provided=yes").body("""{"input": {"user": "alice"}}"""),
        Request(POST, "/v1/query").body("""{"query": "x := data.admins[_]"}"""),
        Request(POST, "/v1/query").body("""{"query": "x := input.a", "input": {"a": 1}}"""),
        Request(POST, "/v1/query").body("""{"query": "_ = 1; x = {1, 2}"}"""),
        Request(POST, "/v1/query").body("""{"query": "true"}"""),
        Request(POST, "/v1/query").body("""{"query": "x := data.nope"}"""),
        Request(POST, "/v1/query").body("""{"query": "x := "}"""),
        Request(POST, "/v1/query").body("""{"query": "x := y"}"""),
        Request(POST, "/v1/query").body("""{"query": "data.authz.conflict", "input": {"x": true}}"""),
        Request(POST, "/v1/query").body("""{"query": 5}"""),
        Request(POST, "/v1/query").body("{}"),
        Request(POST, "/v1/query").body("[1]"),
        Request(POST, "/v1/query"),
        Request(POST, "/v1/query?unknown=x&provided=false").body("""{"query": "x := data.admins[_]"}"""),
    )

    @BeforeAll
    fun startOpa() {
        if (!opaBinary.canExecute()) return
        val port = ServerSocket(0).use { it.localPort }
        opa = ProcessBuilder(opaBinary.absolutePath, "run", "--server", "--addr", "127.0.0.1:$port", TestServers.bundle.toString())
            .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        val client = JavaHttpClient()
        opaClient = { request -> client(request.uri(request.uri.scheme("http").authority("127.0.0.1:$port"))) }
        while (runCatching { Socket("127.0.0.1", port).close() }.isFailure) Thread.sleep(50)
    }

    @AfterAll
    fun stopOpa() {
        opa?.destroy()
    }

    @TestFactory
    fun `the server gives OPA's responses`(): List<DynamicTest> {
        assumeTrue(opa != null, "no opa binary")
        return requests.map { request ->
            DynamicTest.dynamicTest("${request.method} ${request.uri} ${request.bodyString()}") {
                val authenticated = request.header("Authorization", "Bearer alice")
                assertEquals(comparable(opaClient(authenticated)), comparable(rego4k(authenticated)))
            }
        }
    }

    /** The status of [response], and the parts of its JSON body that the test compares. */
    private fun comparable(response: Response): Pair<Int, Value> {
        val json = JsonReader.parse(response.bodyString())
        val errors = (json as? Obj)?.get("errors") as? Arr
        val compared = if (errors == null) json else json.with(Str("errors"), SetV(errors.items.map { (it as Obj)["code"]!! }))
        return response.status.code to compared
    }
}

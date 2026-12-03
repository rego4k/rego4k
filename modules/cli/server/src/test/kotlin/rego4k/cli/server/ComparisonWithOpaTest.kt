package rego4k.cli.server

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import rego4k.encodings.JsonReader
import rego4k.values.Obj
import java.io.File
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Path
import java.time.Duration
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

/**
 * `opa run --server` and `rego4k run --server` with the same flags and the same paths give the same answers of the Data
 * API. Each request goes to both servers. A response with the status 200 must have the same JSON. An error must have the
 * same status and the same `code`, because the messages of the two engines can differ. The test needs the opa binary in
 * `OPA_BIN` or in `.bench-tools/opa`. Without it, the test does not run.
 */
class ComparisonWithOpaTest {
    @TempDir
    lateinit var dir: Path

    private val opa = File(System.getenv("OPA_BIN") ?: "../../../.bench-tools/opa")
    private val bundle = "../../server/policies/src/test/kotlin/rego4k/server/bundle"
    private val client: HttpClient = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()

    /** The requests: a method, a path and a body, or no body for `GET`. */
    private val requests = listOf(
        Triple("GET", "/health", null),
        Triple("GET", "/v1/data", null),
        Triple("GET", "/v1/data/authz", null),
        Triple("GET", "/v1/data/missing", null),
        Triple("POST", "/v1/data/authz/allow", """{"input": {"user": "alice"}}"""),
        Triple("POST", "/v1/data/authz/allow", """{"input": {"user": "carol"}}"""),
        Triple("POST", "/v1/data/authz/users", """{}"""),
        Triple("POST", "/v1/data/authz/fail", """{"input": {"divide": true}}"""),
        Triple("POST", "/v1/data/authz/conflict", """{"input": {"x": true}}"""),
        Triple("POST", "/v1/data/authz/allow", """not JSON"""),
        Triple("GET", "/v1/data/policies/allow", null),
    )

    @Test
    fun `a bundle gives the same answers`() = compare("-b", bundle)

    @Test
    fun `policy files give the same answers`() {
        val policies = dir.resolve("policies").createDirectories()
        policies.resolve("authz.rego").writeText("package authz\n\nallow if input.user in data.users.admins\n\nusers := data.users.admins\n")
        policies.resolve("users").createDirectories().resolve("data.json").writeText("""{"admins": ["alice"]}""")
        compare(policies.toString())
    }

    private fun compare(vararg args: String) {
        assumeTrue(opa.canExecute(), "no opa binary")
        val port = ServerSocket(0).use { it.localPort }
        val process = ProcessBuilder(listOf(opa.path, "run", "--server", "--skip-version-check", "--addr", "localhost:$port") + args)
            .redirectErrorStream(true).redirectOutput(dir.resolve("opa.log").toFile()).start()
        try {
            RunningServer(*args).use { rego4k ->
                waitFor(port)
                for ((method, path, body) in requests) {
                    val expected = send(port, method, path, body)
                    val actual = send(rego4k.port, method, path, body)
                    val what = "$method $path $body"
                    assertEquals(expected.statusCode(), actual.statusCode(), "$what: ${expected.body()} ${actual.body()}")
                    val opaJson = JsonReader.parse(expected.body())
                    val rego4kJson = JsonReader.parse(actual.body())
                    if (expected.statusCode() == 200) {
                        assertEquals(opaJson, rego4kJson, what)
                    } else {
                        assertEquals((opaJson as Obj)["code"], (rego4kJson as Obj)["code"], what)
                    }
                }
            }
        } finally {
            process.destroy()
            process.waitFor()
        }
    }

    private fun waitFor(port: Int) {
        val deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos()
        while (runCatching { send(port, "GET", "/health", null).statusCode() }.getOrNull() != 200) {
            check(System.nanoTime() < deadline) { "opa did not start" }
            Thread.sleep(50)
        }
    }

    private fun send(port: Int, method: String, path: String, body: String?): HttpResponse<String> {
        val request = HttpRequest.newBuilder(URI.create("http://localhost:$port$path"))
            .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody())
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString())
    }
}

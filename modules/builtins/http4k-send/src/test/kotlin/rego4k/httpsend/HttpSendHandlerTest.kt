package rego4k.httpsend

import org.http4k.client.JavaHttpClient
import org.http4k.core.HttpHandler
import org.http4k.core.Method.GET
import org.http4k.core.Response
import org.http4k.core.Status
import org.http4k.core.then
import org.http4k.filter.ClientFilters
import org.http4k.routing.bind
import org.http4k.routing.routes
import org.http4k.server.SunHttp
import org.http4k.server.asServer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.encodings.JsonReader
import rego4k.errors.RegoException
import rego4k.stdlib.stdlib
import rego4k.values.*
import java.net.http.HttpClient
import java.time.Duration
import rego4k.re2.Re2Engine

/**
 * The behaviour of `http.send` that the cases of `http-send.yaml` cannot show, because OPA's server cannot fail on
 * purpose: the failures of the handler, the retries, and the cache of a failure. It also shows a difference from OPA:
 * a method that http4k does not have.
 */
class HttpSendHandlerTest {
    private fun query(handler: HttpHandler, query: String, strict: Boolean = true) =
        Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.httpSend(handler)).compile(emptyMap()).query(query, strictBuiltinErrors = strict).singleOrNull()?.get("x")

    private fun json(text: String) = JsonReader.parse(text)

    @Test
    fun `the example in the KDoc replaces the http send of the standard library`() {
        val users = routes("/users/{id}" bind GET to { Response(Status.OK).header("Content-Type", "application/json").body("""{"admin": true}""") })
        assertEquals(Bool.TRUE, query(users, """x := http.send({"method": "get", "url": "http://users/users/alice"}).body.admin"""))
    }

    @Test
    fun `the example in the KDoc sends a request with an http4k client and a filter`() {
        val server = testApp().asServer(SunHttp(0)).start()
        try {
            val client = ClientFilters.BearerAuth("token").then(JavaHttpClient(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()))
            assertEquals(
                json("""["Bearer token"]"""),
                query(client, """x := http.send({"method": "get", "url": "http://127.0.0.1:${server.port()}/echo"}).body.headers.authorization"""),
            )
        } finally {
            server.stop()
        }
    }

    @Test
    fun `a handler that gives a client generated status fails`() {
        val refused: HttpHandler = { Response(Status.CONNECTION_REFUSED) }
        assertEquals(
            json("""{"status_code": 0, "error": {"code": "eval_http_send_network_error", "message": "Get \"http://h/x\": Connection Refused"}}"""),
            query(refused, """x := http.send({"method": "get", "url": "http://h/x", "raise_error": false})"""),
        )
    }

    @Test
    fun `a handler that throws an exception fails`() {
        val broken: HttpHandler = { throw IllegalStateException("broken") }
        val e = assertThrows<RegoException> { query(broken, """x := http.send({"method": "post", "url": "http://h/x"})""") }
        assertEquals("eval_builtin_error: http.send: Post \"http://h/x\": broken", "${e.code}: ${e.message}")
    }

    @Test
    fun `a time-out has OPA's message, and in non-strict mode the call is undefined`() {
        val slow: HttpHandler = { Response(Status.CLIENT_TIMEOUT) }
        val e = assertThrows<RegoException> { query(slow, """x := http.send({"method": "get", "url": "http://h/x"})""") }
        assertEquals("http.send: Get http://h/x: request timed out", e.message)
        assertEquals(null, query(slow, """x := http.send({"method": "get", "url": "http://h/x"})""", strict = false))
    }

    /** OPA sends each method that is a token. An http4k `Method` is an enum, so the builtin cannot send another method. */
    @Test
    fun `a method that http4k does not have is a network error`() {
        assertEquals(
            json("""{"status_code": 0, "error": {"code": "eval_http_send_network_error", "message": "Propfind \"http://u:***@h/x#f\": http4k has no method \"PROPFIND\""}}"""),
            query(testApp(), """x := http.send({"method": "propfind", "url": "http://u:p@h/x#f", "raise_error": false})"""),
        )
    }

    @Test
    fun `an http4k client that cannot connect fails`() {
        val result = query(JavaHttpClient(), """x := http.send({"method": "get", "url": "http://127.0.0.1:1/x", "raise_error": false}).error""") as Obj
        assertEquals(Str("eval_http_send_network_error"), result["code"])
        assertTrue((result["message"] as Str).value.startsWith("Get \"http://127.0.0.1:1/x\": "), result.toString())
    }

    /** A handler that fails [failures] times, and then gives the number of its calls. */
    private class Flaky(private val failures: Int) : HttpHandler {
        var calls = 0
        override fun invoke(request: org.http4k.core.Request): Response =
            if (++calls <= failures) Response(Status.CONNECTION_REFUSED) else Response(Status.OK).body("$calls")
    }

    @Test
    fun `the builtin tries again max_retry_attempts times`() {
        assertEquals(Str("3"), query(Flaky(2), """x := http.send({"method": "get", "url": "http://h/x", "max_retry_attempts": 2}).raw_body"""))
        assertEquals(
            Str("Get \"http://h/x\": Connection Refused"),
            query(Flaky(2), """x := http.send({"method": "get", "url": "http://h/x", "max_retry_attempts": 1, "raise_error": false}).error.message"""),
        )
    }

    @Test
    fun `the cache of the query keeps a failure`() {
        val flaky = Flaky(1)
        val request = """{"method": "get", "url": "http://h/x", "raise_error": false}"""
        assertEquals(
            json("""["eval_http_send_network_error", "eval_http_send_network_error", "2"]"""),
            query(flaky, """x := [http.send($request).error.code, http.send($request).error.code, http.send(object.union($request, {"headers": {}})).raw_body]"""),
        )
        assertEquals(2, flaky.calls)
    }

    @Test
    fun `the builtin stops at the 10th redirect`() {
        var calls = 0
        val loop: HttpHandler = { calls++; Response(Status.FOUND).header("Location", "/loop") }
        assertEquals(
            Str("Get \"/loop\": stopped after 10 redirects"),
            query(loop, """x := http.send({"method": "get", "url": "http://h/loop", "enable_redirect": true, "raise_error": false}).error.message"""),
        )
        assertEquals(10, calls)
    }

    @Test
    fun `the builtin declares that it calls yaml unmarshal, so that tree shaking keeps it`() {
        assertEquals(setOf("yaml.unmarshal"), Builtins.httpSend(testApp())["http.send"]!!.calls)
    }

    @Test
    fun `without yaml unmarshal, the builtin does not decode YAML`() {
        val yaml: HttpHandler = { Response(Status.OK).header("Content-Type", "application/yaml").body("a: 1") }
        assertEquals(Null, query(yaml, """x := http.send({"method": "get", "url": "http://h/x"}).body"""))
    }
}

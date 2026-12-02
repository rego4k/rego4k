package rego4k.fuzz.engines

import rego4k.fuzz.FuzzCase
import rego4k.fuzz.comparison.Json
import rego4k.fuzz.comparison.Outcome
import java.io.File
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Evaluates a case in native OPA. The class starts one `opa run --server` process and uses it for all cases.
 * For each case, it does these steps:
 * 1. It replaces the data document (`PUT /v1/data`).
 * 2. It adds the modules (`PUT /v1/policies/mN`). If a module needs a later module, it tries that module again
 *    after the others. If two modules need each other, OPA cannot add them one at a time. Then the outcome is [NEEDS_EACH_OTHER].
 * 3. It evaluates the query (`POST /v1/query`). The engine adds the expression `true` to the end of the query.
 *    If a query has only one expression, the query API returns the value of that expression, also if it is `false`.
 *    The conformance suite and rego4k do not do this: a `false` expression has no solution.
 *    The server parses the query also as rules, but the `rego` package and `opa eval` do not (`SkipRules`). Thus the
 *    server rejects `not contains(x, "a")`: "not keyword cannot be used for rule name". For a parse error of the
 *    query, the outcome is [QUERY_REJECTED].
 * 4. It deletes the modules.
 * 5. It examines the shared empty values of OPA (see [SHARED_EMPTY_VALUES]). If the case changed one, the engine
 *    starts a new OPA process.
 *
 * The query API has no strict mode for builtin errors. Thus builtin errors make a call undefined.
 * The engine keeps the JSON text of each solution, for example the number `1.0`.
 * If OPA gives no response after 15 s, the outcome is [Outcome.Unsupported].
 *
 * A case can stop the OPA process, for example with a deep recursion. Then the connection fails. The engine starts a
 * new OPA process and tries the case one more time. If it fails again, the outcome is [Outcome.Unsupported]. Thus each
 * run gives the same outcome for the case, and the later cases of the thread still run.
 */
class OpaServer(private val opa: File) : Engine, AutoCloseable {
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()
    private var port = 0
    private var base = ""
    private var process = start()

    /**
     * Starts an OPA server on a free port. Two workers must not get the same port: else the server of the second
     * worker cannot bind it and stops, and both workers send their cases to the first server. Thus each port is
     * taken only one time in the process, and the server must still run after it is healthy.
     */
    private fun start(): Process {
        do port = ServerSocket(0).use { it.localPort } while (!TAKEN.add(port))
        base = "http://127.0.0.1:$port"
        val started = ProcessBuilder("sh", "-c", STOP_WITH_STDIN, opa.absolutePath, "run", "--server", "--addr", "127.0.0.1:$port",
            "--log-level", "error", "--disable-telemetry", "--skip-version-check")
            .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        val deadline = System.nanoTime() + 20_000_000_000L
        while (!healthy()) {
            check(started.isAlive) { "opa exited with code ${started.exitValue()}" }
            check(System.nanoTime() < deadline) { "opa server did not become healthy" }
            Thread.sleep(10)
        }
        Thread.sleep(100)
        check(started.isAlive) { "opa exited with code ${started.exitValue()}" }
        return started
    }

    private fun restart() {
        stop()
        process = start()
    }

    /** Closes the standard input of the server, so that `sh` stops it (see [STOP_WITH_STDIN]). */
    private fun stop() {
        process.outputStream.close()
        if (!process.waitFor(5, TimeUnit.SECONDS)) process.destroyForcibly().waitFor()
    }

    private fun healthy() = try {
        http.send(HttpRequest.newBuilder(URI("$base/health")).GET().build(), HttpResponse.BodyHandlers.discarding()).statusCode() == 200
    } catch (_: java.io.IOException) {
        false
    }

    override fun eval(case: FuzzCase): Outcome {
        repeat(2) {
            try {
                return evalOnce(case)
            } catch (_: java.io.IOException) {
                restart()
            }
        }
        return Outcome.Unsupported("the OPA server stopped")
    }

    private fun evalOnce(case: FuzzCase): Outcome {
        val put = mutableListOf<String>()
        try {
            send("PUT", "/v1/data", case.data).let { if (!it.ok) return Outcome.Unsupported("data: ${it.body}") }
            var pending = case.modules.withIndex().toList()
            while (pending.isNotEmpty()) {
                val responses = pending.associateWith { (i, m) -> send("PUT", "/v1/policies/m$i", m) }
                responses.filterValues { it.ok }.keys.forEach { put += "m${it.index}" }
                val rejected = responses.filterValues { !it.ok }
                if (rejected.size == pending.size) {
                    return if (pending.size == 1) opaFailure(Json.parse(rejected.values.first().body) as Json.Object) else NEEDS_EACH_OTHER
                }
                pending = rejected.keys.toList()
            }
            val request = "{\"query\":${Json.Text(case.query + "\ntrue").text()}" + (case.input?.let { ",\"input\":$it" } ?: "") + "}"
            val response = send("POST", "/v1/query", request)
            if (!response.ok) return opaFailure(Json.parse(response.body) as Json.Object).let { if (it is Outcome.Failure && it.code == "rego_parse_error") QUERY_REJECTED else it }
            val rows = (Json.parse(response.body) as Json.Object)["result"] as Json.Array?
            return Outcome.Solutions(rows?.items?.map { it.text() } ?: emptyList())
        } catch (_: HttpTimeoutException) {
            return Outcome.Unsupported("timeout")
        } finally {
            if (process.isAlive) {
                delete(put)
                if (!sharedEmptyValuesAreEmpty()) restart()
            }
        }
    }

    /** True if the [SHARED_EMPTY_VALUES] of the OPA process are still empty. */
    private fun sharedEmptyValuesAreEmpty(): Boolean {
        val response = send("POST", "/v1/query", "{\"query\":${Json.Text(SHARED_EMPTY_VALUES).text()}}")
        return response.ok && Json.parse(response.body).text() == EMPTY_VALUES_RESULT
    }

    /**
     * Deletes the modules [ids]. OPA rejects the deletion of a module that a remaining module needs. Thus the engine
     * tries the rejected modules again after the others. If no module can go, the engine starts a new OPA process,
     * so that no module of this case stays for the next case.
     */
    private fun delete(ids: List<String>) {
        var pending = ids.reversed()
        while (pending.isNotEmpty()) {
            val rejected = pending.filter { !send("DELETE", "/v1/policies/$it", "").ok }
            if (rejected.size == pending.size) return restart()
            pending = rejected
        }
    }

    private class Response(val status: Int, val body: String) {
        val ok get() = status in 200..299
    }

    private fun send(method: String, path: String, body: String): Response {
        val request = HttpRequest.newBuilder(URI("$base$path")).timeout(Duration.ofSeconds(15))
            .method(method, HttpRequest.BodyPublishers.ofString(body)).header("Content-Type", "application/json").build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofString())
        return Response(response.statusCode(), response.body())
    }

    override fun close() = stop()

    companion object {
        /**
         * The script of `sh` that runs the server (`$0` with the args `$@`). The server must stop when this JVM stops
         * in any way, also without `close`: for example, PIT stops a JVM at the time limit of a test. Then the operating
         * system closes the standard input of `sh`. A second process reads the standard input (as fd 3, because a
         * process in the background reads `/dev/null`), and stops the server when it ends. `sh` ends with the server.
         */
        private const val STOP_WITH_STDIN =
            "exec 3<&0; \"\$0\" \"\$@\" <&- & server=\$!; (cat <&3 > /dev/null; kill \$server 2> /dev/null) & wait \$server"

        /**
         * A query that gives the shared empty object, array and set of OPA (`ast.InternedEmptyObject`, `...Array` and
         * `...Set`). Some builtins give these values, for example `object.union_n([])`, and the compiler puts the empty
         * object in place of `rego.metadata.rule()` for a rule without annotations. A fault of OPA can change a shared
         * value. For example, with the data `{"d": {"b": 1}, "p": {"base": {}}}`, this query adds the key `b` to the
         * empty object:
         * `not input.a != input.a with input as data.p.base with input.a.b as data.d with input.a as {k: 1 | some k in []}`.
         * Then each later case in the process sees the changed value. For example, `rego.metadata.rule()` gives
         * `{"b": {"b": 1}}`, and a case can get a `rego_type_error` "match error" that it does not get alone.
         */
        private const val SHARED_EMPTY_VALUES = "x := [object.union_n([]), array.slice([], 0, 0), set() & set()]"

        /** The response to [SHARED_EMPTY_VALUES] if the values are empty. A set is an array in JSON. */
        private val EMPTY_VALUES_RESULT = Json.parse("{\"result\":[{\"x\":[{},[],[]]}]}").text()

        /** The ports that the servers of this process use or used. */
        private val TAKEN = ConcurrentHashMap.newKeySet<Int>()

        /** The outcome of a case whose modules need each other. The server cannot add them one at a time. */
        val NEEDS_EACH_OTHER = Outcome.Unsupported("modules that need each other")

        /** The outcome of a query with a parse error. The server parses a query in another way than `opa eval`. */
        val QUERY_REJECTED = Outcome.Unsupported("a query that the server rejects")
    }
}

package rego4k.fuzz.engines

import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.fuzz.FuzzCase
import rego4k.fuzz.Outcome
import rego4k.fuzz.jsonForm
import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.SetV
import rego4k.values.Str
import rego4k.values.Value
import java.io.File
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * Evaluates a case in native OPA. The class starts one `opa run --server` process and uses it for all cases.
 * For each case, it does these steps:
 * 1. It replaces the data document (`PUT /v1/data`).
 * 2. It adds the modules (`PUT /v1/policies/mN`). If a module needs a later module, it tries that module again
 *    after the others. If two modules need each other, OPA cannot add them one at a time. Then the case is unsupported.
 * 3. It evaluates the query (`POST /v1/query`). The engine adds the expression `true` to the end of the query.
 *    If a query has only one expression, the query API returns the value of that expression, also if it is `false`.
 *    The conformance suite and rego4k do not do this: a `false` expression has no solution.
 * 4. It deletes the modules.
 *
 * The API uses JSON. Thus, if the input or the data has a set or a key that is not a string, the case is unsupported.
 * The query API has no strict mode for builtin errors. Thus builtin errors make a call undefined.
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

    private fun start(): Process {
        port = ServerSocket(0).use { it.localPort }
        base = "http://127.0.0.1:$port"
        val started = ProcessBuilder(opa.absolutePath, "run", "--server", "--addr", "127.0.0.1:$port",
            "--log-level", "error", "--disable-telemetry", "--skip-version-check")
            .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        val deadline = System.nanoTime() + 20_000_000_000L
        while (!healthy()) {
            check(started.isAlive) { "opa exited with code ${started.exitValue()}" }
            check(System.nanoTime() < deadline) { "opa server did not become healthy" }
            Thread.sleep(10)
        }
        return started
    }

    private fun restart() {
        process.destroyForcibly().waitFor()
        process = start()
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
            if (case.input?.let { jsonForm(it) != it } == true || jsonForm(case.data) != case.data) return Outcome.Unsupported("not JSON")
            send("PUT", "/v1/data", json(case.data)).let { if (!it.ok) return Outcome.Unsupported("data: ${it.body}") }
            var pending = case.modules.withIndex().toList()
            while (pending.isNotEmpty()) {
                val responses = pending.associateWith { (i, m) -> send("PUT", "/v1/policies/m$i", m) }
                responses.filterValues { it.ok }.keys.forEach { put += "m${it.index}" }
                val rejected = responses.filterValues { !it.ok }
                if (rejected.size == pending.size) {
                    return if (pending.size == 1) failure(rejected.values.first().body) else Outcome.Unsupported("modules that need each other")
                }
                pending = rejected.keys.toList()
            }
            val request = Obj(listOfNotNull(Str("query") to Str(case.query + "\ntrue"), case.input?.let { Str("input") to it }))
            val response = send("POST", "/v1/query", json(request))
            if (!response.ok) return failure(response.body)
            val rows = (JsonReader.parse(response.body) as Obj)["result"] as Arr?
            return Outcome.Solutions(SetV(rows?.items ?: emptyList()))
        } catch (_: HttpTimeoutException) {
            return Outcome.Unsupported("timeout")
        } finally {
            if (process.isAlive) put.forEach { runCatching { send("DELETE", "/v1/policies/$it", "") } }
        }
    }

    /** Reads an error response. If it has no Rego error code, OPA could not run the case. */
    private fun failure(body: String): Outcome {
        val response = JsonReader.parse(body) as Obj
        val error = ((response["errors"] as Arr?)?.items?.firstOrNull() ?: response) as Obj
        val code = (error["code"] as Str).value
        val message = (error["message"] as Str).value
        return if (code.startsWith("rego_") || code.startsWith("eval_")) Outcome.Failure(code, message) else Outcome.Unsupported("$code: $message")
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

    private fun json(v: Value) = JsonWriter.write(v, escapeHtml = false).toString()

    override fun close() {
        process.destroy()
        if (!process.waitFor(5, TimeUnit.SECONDS)) process.destroyForcibly()
    }
}

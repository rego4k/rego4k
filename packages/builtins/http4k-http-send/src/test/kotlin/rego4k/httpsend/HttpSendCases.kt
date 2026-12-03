package rego4k.httpsend

import org.http4k.core.HttpHandler
import org.http4k.core.Response
import org.http4k.core.Status
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.values.*
import java.io.File

/**
 * A case of `http-send.yaml`: a query that calls `http.send` on the [testApp], and OPA's result. In the [query], the
 * [modules] and the results, `{{host}}` is the host and the port of the app, and `{{other}}` is a second name for the
 * same app, so that a redirect can go to a different host.
 */
class HttpSendCase(
    val note: String,
    val query: String,
    val modules: String?,
    /** OPA's value of the variable `x` of the query, as JSON. */
    val want: String?,
    /** OPA's error with `--strict-builtin-errors`, as `code: message`. */
    val wantError: String?,
) {
    /** OPA's outcome. */
    val wanted: HttpSendOutcome get() = HttpSendOutcome(want?.let { JsonReader.parse(it) }, wantError)

    /** [text] with [host] and [other] in place of `{{host}}` and `{{other}}`. */
    fun fill(text: String, host: String, other: String) = text.replace("{{host}}", host).replace("{{other}}", other)

    companion object {
        val all: List<HttpSendCase> by lazy {
            @Suppress("UNCHECKED_CAST") // the YAML file is a list of maps of strings
            val cases = Load(LoadSettings.builder().build()).loadFromString(File("src/test/kotlin/rego4k/httpsend/http-send.yaml").readText()) as List<Map<String, String>>
            cases.map { HttpSendCase(it.getValue("note"), it.getValue("query"), it["modules"], it["want"], it["want_error"]) }
        }
    }
}

/** The value of `x` in the query, or the error of the query as `code: message`. */
data class HttpSendOutcome(val x: Value?, val error: String?) {
    /** This outcome as the fields of a case in `http-send.yaml`. */
    override fun toString() = if (x != null) "want: '${JsonWriter.write(x)}'" else "want_error: '$error'"

    /** This outcome with `{{host}}` and `{{other}}` in place of [host] and [other]. */
    fun unfilled(host: String, other: String): HttpSendOutcome {
        fun unfill(text: String) = text.replace(host, "{{host}}").replace(other, "{{other}}")
        return HttpSendOutcome(x?.let { JsonReader.parse(unfill(JsonWriter.write(it).toString())) }, error?.let(::unfill))
    }
}

/**
 * The app that the cases call. OPA calls it on a server on localhost, and rego4k calls it in memory. It has these paths:
 * - `/echo` and each path below it give the request as JSON: the method, the path, the query, the body, and the
 *   headers in lower case. It does not give the headers that the client of OPA adds (`accept-encoding`, `user-agent`,
 *   `content-length` and `connection`). It gives `host` as the `Host` header, or else as the host of the URL.
 * - `/status/{code}` gives the status `code`, with the `body` and the `type` (the `Content-Type`) of the URL query.
 * - `/redirect/{code}` gives the status `code`, with the URL query `to` as the `Location`.
 * - `/headers` gives a header with two values and a header with an empty value.
 * - `/count` gives the number of requests to `/count` so far, with the status `code` of the URL query (200 if it has none).
 */
fun testApp(): HttpHandler {
    var count = 0
    return { request ->
        val path = request.uri.path
        fun status(code: Int = path.substringAfterLast('/').toInt()) = Status.fromCode(code) ?: Status(code, "")
        when {
            path.startsWith("/echo") -> {
                val headers = request.headers.filter { (name, _) -> name.lowercase() !in CLIENT_HEADERS }
                    .groupBy({ (name, _) -> name.lowercase() }, { (_, value) -> Str(value ?: "") })
                    .mapValues { (_, values) -> Arr(values) as Value } + ("host" to Arr(listOf(Str(request.header("Host") ?: request.uri.authority))))
                val echo = Obj.of(
                    "method" to Str(request.method.name), "path" to Str(path), "query" to Str(request.uri.query),
                    "body" to Str(request.bodyString()), "headers" to Obj(headers.map { (k, v) -> Str(k) to v }),
                )
                Response(Status.OK).header("Content-Type", "application/json").body(JsonWriter.write(echo).toString())
            }
            path.startsWith("/status/") ->
                Response(status()).body(request.query("body") ?: "").let { r -> request.query("type")?.let { r.header("Content-Type", it) } ?: r }
            path.startsWith("/redirect/") -> Response(status()).let { r -> request.query("to")?.let { r.header("Location", it) } ?: r }
            path == "/headers" -> Response(Status.OK).header("X-Multi", "a").header("X-Multi", "b").header("X-Empty", "")
            path == "/count" -> Response(status(request.query("code")?.toInt() ?: 200)).body("${++count}")
            else -> Response(Status.NOT_FOUND)
        }
    }
}

private val CLIENT_HEADERS = setOf("accept-encoding", "user-agent", "content-length", "connection", "host")

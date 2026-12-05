package rego4k.opa.server

import org.http4k.core.HttpHandler
import org.http4k.core.Method
import org.http4k.core.Request
import rego4k.encodings.JsonReader
import rego4k.opa.OpaException
import rego4k.values.Obj
import rego4k.values.Value
import java.net.URLEncoder

/** The requests and the responses of OPA's REST API. */
object OpaHttp {
    /**
     * Sends a request with the [method], the [path] and the [body] with [http], and gives the JSON of the response. An
     * empty body is `{}`. If the status is not 2xx, the function throws an [OpaException] with the code and the
     * message of OPA's error, and its errors of Rego.
     */
    @JvmOverloads fun send(http: HttpHandler, method: Method, path: String, body: String, contentType: String = "application/json"): Value {
        val response = http(Request(method, path).header("Content-Type", contentType).body(body))
        val text = response.bodyString()
        val json = if (text.isBlank()) Obj.EMPTY else JsonReader.parse(text)
        if (response.status.successful) return json
        val error = json as? Obj ?: throw OpaException("$method $path: ${response.status}: $text")
        throw OpaException("${error["code"]}: ${error["message"]}", error["errors"]?.let(OpaException::regoErrors).orEmpty())
    }

    /** The [parts] of a path, each encoded for a URL, after a `/`: `["authz", "allow"]` is `/authz/allow`. No parts is empty. */
    fun path(parts: List<String>): String = parts.joinToString("") { "/" + URLEncoder.encode(it, Charsets.UTF_8).replace("+", "%20") }
}

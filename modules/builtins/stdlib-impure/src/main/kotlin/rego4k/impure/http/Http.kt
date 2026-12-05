package rego4k.impure.http

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.builtins.*
import rego4k.encodings.*
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import rego4k.values.*
import rego4k.stdlib.http.HttpSendFilter
import rego4k.stdlib.http.InvalidRequestException
import rego4k.stdlib.http.RequestUrl
import rego4k.stdlib.http.requestMethod
import rego4k.stdlib.http.validateHttpRequestOperand
import rego4k.optins.Rego4kVolatile

/**
 * `http.send`, with `java.net.http`. It supports the common request options. It accepts the caching options but ignores them.
 * It is impure, because it uses the network. A record of a call holds what [HttpSendFilter] allows.
 *
 * It checks the method and reads the URL as Go's `http.NewRequest` does, and it gives the errors of Go's client before a
 * connection with OPA's codes and messages (see [requestMethod] and [RequestUrl]). `java.net.http` sends each method
 * that is a token, for example `PROPFIND`, except `CONNECT`. For `CONNECT`, the builtin gives a network error with the
 * message of Java.
 */
object Http {
    @OptIn(Rego4kVolatile::class)
    val all = listOf(
        // A text `timeout` is a Go duration. `time.parse_duration_ns` reads it as OPA does.
        Builtin.Impure("http.send", Type.function("request" to Type.objectOf(ScalarType.STRING, Type.ANY), result = "response" to Type.objectOf(Type.ANY, Type.ANY)), record = HttpSendFilter(), calls = setOf("yaml.unmarshal", "time.parse_duration_ns"), description = "Returns a HTTP response to the given HTTP request.") { args ->
            val req = args.obj(0)
            validateHttpRequestOperand(req)
            val raiseError = (req["raise_error"] as? Bool)?.value ?: true
            try {
                val methodText = (req["method"] as? Str)?.value ?: throw OperandTypeException("method must be a string")
                val urlText = (req["url"] as? Str)?.value ?: throw OperandTypeException("url must be a string")
                // Go's `http.NewRequest` checks the method before the URL.
                val (method, url) = try {
                    requestMethod(methodText) to RequestUrl.parse(urlText)
                } catch (e: InvalidRequestException) {
                    // OPA gives an error of `http.NewRequest` as an error of the builtin, at the location of the call.
                    if (raiseError) throw BuiltinException(e.message)
                    return@Impure errorResult("eval_http_send_internal_error", e.locatedMessage(location))
                }
                url.sendError?.let { throw IOException(url.errorMessage(method, it)) }
                val body: String? = (req["raw_body"] as? Str)?.value ?: req["body"]?.let { JsonWriter.write(it).toString() }
                val timeout = (req["timeout"] as? Str)?.let { Duration.ofNanos((call("time.parse_duration_ns", it) as Num).value.toLong()) }
                    ?: (req["timeout"] as? Num)?.let { Duration.ofNanos(it.value.toLong()) } ?: Duration.ofSeconds(5)
                val client = HttpClient.newBuilder()
                    .followRedirects(if ((req["enable_redirect"] as? Bool)?.value == true) HttpClient.Redirect.NORMAL else HttpClient.Redirect.NEVER)
                    .connectTimeout(timeout).build()
                val rb = HttpRequest.newBuilder(URI(url.target)).timeout(timeout)
                    .method(method, if (body != null) HttpRequest.BodyPublishers.ofString(body) else HttpRequest.BodyPublishers.noBody())
                val headers = (req["headers"] as? Obj)?.entries.orEmpty()
                headers.forEach { (k, v) -> rb.header((k as Str).value, (v as? Str)?.value ?: v.toString()) }
                // As in Go, the user of the URL becomes an `Authorization` header, if the request has no such header.
                url.authorization?.let { if (headers.none { (k, _) -> (k as Str).value.equals("Authorization", ignoreCase = true) }) rb.header("Authorization", it) }
                val resp = client.send(rb.build(), HttpResponse.BodyHandlers.ofString())
                val raw = resp.body()
                val ctype = resp.headers().firstValue("content-type").orElse("")
                val parsed: Value? = when {
                    ctype.contains("json") || (req["force_json_decode"] as? Bool)?.value == true -> try { JsonReader.parse(raw) } catch (e: Exception) { null }
                    // YAML needs the yaml.unmarshal builtin (rego4k-builtins-yaml). Without it, the body is not decoded.
                    (ctype.contains("yaml") || (req["force_yaml_decode"] as? Bool)?.value == true) && "yaml.unmarshal" in builtins ->
                        try { call("yaml.unmarshal", Str(raw)) } catch (e: BuiltinException) { null }
                    else -> null
                }
                Obj(listOf(
                    Str("status") to Str("${resp.statusCode()}"),
                    Str("status_code") to Num(resp.statusCode()),
                    Str("body") to (parsed ?: Null),
                    Str("raw_body") to Str(raw),
                    Str("headers") to Obj(resp.headers().map().map { (k, v) -> Str(k.lowercase()) to Arr(v.map { Str(it) }) }),
                ))
            } catch (e: BuiltinException) {
                throw e
            } catch (e: Exception) {
                val message = e.message ?: e.javaClass.simpleName
                if (raiseError) throw BuiltinException(message)
                errorResult("eval_http_send_network_error", message)
            }
        },
    )

    /** The result of `http.send` with `raise_error: false` for an error with [code] and [message]. */
    @Rego4kVolatile fun errorResult(code: String, message: String): Obj =
        Obj.of("status_code" to Num(0), "error" to Obj.of("code" to Str(code), "message" to Str(message)))
}

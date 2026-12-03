package rego4k.httpsend.exchanges

import org.http4k.core.Body
import org.http4k.core.Method
import org.http4k.core.Request
import org.http4k.core.Uri
import rego4k.builtins.BuiltinException
import rego4k.encodings.JsonWriter
import rego4k.stdlib.go.time.parseGoDuration
import rego4k.stdlib.go.GoFmt
import rego4k.httpsend.go.GoHeaders
import rego4k.stdlib.go.GoStrconv
import rego4k.stdlib.http.InvalidRequestException
import rego4k.stdlib.http.RequestUrl
import rego4k.stdlib.http.requestMethod
import rego4k.values.*
import java.nio.ByteBuffer
import rego4k.optins.Rego4kVolatile

/**
 * The http4k URI of the URL that Go's client sends: the scheme, the host, the port, the escaped path and the query. It
 * has no user and no fragment. An IPv6 address is in brackets. If the port is not an `Int`, the URI has no port, but
 * then Go's client does not send the request (see [RequestUrl.sendError]).
 */
@Rego4kVolatile fun RequestUrl.uri(): Uri = Uri(
    scheme, "", if (hostname.contains(':')) "[$hostname]" else hostname, port.toIntOrNull(),
    requestUri.substringBefore('?'), requestUri.substringAfter('?', ""), "",
)

/**
 * A request object of `http.send`, after the checks of OPA and of Go's `http.NewRequest`: the [method] in upper case, the
 * [url], the [headers], the [body], and whether the builtin follows redirects.
 *
 * The constructor is private, because a request must pass the checks. `of` makes it.
 */
@Rego4kVolatile class OutgoingRequest private constructor(
    val method: String,
    val url: RequestUrl,
    private val headers: List<Pair<String, String>>,
    private val body: ByteArray?,
    val enableRedirect: Boolean,
) {
    /** Go's `urlErrorOp`: the method in the message of a network error, for example `Get`. */
    val op: String = method.take(1) + method.drop(1).lowercase()

    /**
     * The http4k request. It throws a [SendError.network] if Go's client cannot send the request (see
     * [RequestUrl.sendError]), or if http4k has no such method. An http4k [Method] is an enum. Thus the builtin cannot
     * send a method that is not in it, for example `PROPFIND`, but Go sends each method that is a token.
     */
    fun request(): Request {
        url.sendError?.let { throw SendError.network(op, url.text, it) }
        val httpMethod = Method.entries.find { it.name == method }
            ?: throw SendError.network(op, url.text, "http4k has no method ${GoStrconv.quote(method)}")
        val request = Request(httpMethod, url.uri()).headers(headers)
        return if (body == null) request else request.body(Body(ByteBuffer.wrap(body)))
    }

    companion object {
        /** The fields that must be strings, if they are in the request object. */
        private val STRING_FIELDS = setOf(
            "method", "url", "raw_body", "tls_ca_cert", "tls_ca_cert_file", "tls_ca_cert_env_variable", "tls_client_cert",
            "tls_client_cert_file", "tls_client_cert_env_variable", "tls_client_key", "tls_client_key_file",
            "tls_client_key_env_variable", "tls_server_name",
        )

        /**
         * The request for the request object [obj], as OPA's `createHTTPRequest` makes it. It reads the fields in the
         * order of their names, and it throws a [RequestError] for the first field that is not valid:
         * - It uses `method` (see [requestMethod]), `url`, `headers` with the canonical names of Go (`Content-Type` for
         *   `content-type`), and `enable_redirect`.
         * - It reads the URL as Go's `url.Parse` does (see [RequestUrl]). The http4k request has the URL that Go sends,
         *   without the user and the fragment. As in Go, the user becomes an `Authorization` header, if the request
         *   object has no such header.
         * - The body is `raw_body`, or else the JSON text of `body`. As in OPA, `"` characters at the start and at the
         *   end of a string field are removed: a `raw_body` of `"\"x\""` sends `x`.
         * - It examines the types of the TLS fields and the syntax of `timeout`, as OPA does, but it does not use their
         *   values. The handler of the application has its own TLS configuration and time-outs.
         */
        fun of(obj: Obj): OutgoingRequest {
            var method = ""
            var url = ""
            var body: ByteArray? = null
            var enableRedirect = false
            var headers = Obj.EMPTY
            try {
                for ((k, v) in obj.entries) {
                    val field = (k as Str).value
                    if (v !is Str && field in STRING_FIELDS) throw RequestError("${GoStrconv.quote(field)} must be a string")
                    when (field) {
                        "method" -> method = (v as Str).value.trim('"')
                        "url" -> url = (v as Str).value.trim('"')
                        "enable_redirect" -> enableRedirect = GoStrconv.parseBool(RegoText.format(v))
                        "body" -> body = JsonWriter.write(v).toString().toByteArray()
                        "raw_body" -> body = (v as Str).bytes().trimQuotes()
                        "tls_use_system_certs", "tls_insecure_skip_verify" -> GoStrconv.parseBool(RegoText.format(v))
                        "headers" -> headers = v as? Obj ?: throw RequestError("invalid type for headers key")
                        "timeout" -> checkTimeout(v)
                    }
                }
            } catch (e: GoStrconv.NumError) {
                throw RequestError(e.message!!)
            }
            // Go's `http.NewRequest` checks the method before the URL.
            val (requestMethod, requestUrl) = try {
                requestMethod(method) to RequestUrl.parse(url)
            } catch (e: InvalidRequestException) {
                throw RequestError(e.message)
            }
            var requestHeaders = headers.entries.map { (k, v) -> GoHeaders.canonicalKey((k as Str).value) to headerValue(v) }
            val authorization = requestUrl.authorization
            if (authorization != null && requestHeaders.firstOrNull { it.first == "Authorization" }?.second.isNullOrEmpty()) {
                requestHeaders = requestHeaders.filter { it.first != "Authorization" } + ("Authorization" to authorization)
            }
            return OutgoingRequest(requestMethod, requestUrl, requestHeaders, body, enableRedirect)
        }

        /** The bytes without the `"` bytes at the start and at the end, as Go's `strings.Trim(s, "\"")` gives them. */
        private fun ByteArray.trimQuotes(): ByteArray {
            val quote = '"'.code.toByte()
            val start = indexOfFirst { it != quote }.let { if (it < 0) size else it }
            val end = indexOfLast { it != quote } + 1
            return if (start >= end) ByteArray(0) else copyOfRange(start, end)
        }

        private fun headerValue(v: Value): String = (v as? Str)?.value ?: throw RequestError("invalid type for headers value ${GoFmt.quoteValue(v)}")

        /** Throws the error of OPA's `parseTimeout`: an int64 of nanoseconds, or a Go duration such as `"5s"`. */
        private fun checkTimeout(v: Value) {
            when (v) {
                is Num -> if (v.toInt64OrNull() == null) throw RequestError("invalid timeout number value ${v.text}, must be int64")
                is Str -> if (v.value.toLongOrNull() == null) {
                    try {
                        parseGoDuration(v)
                    } catch (e: BuiltinException) {
                        throw RequestError("invalid timeout value ${RegoText.format(v)}: ${e.message}")
                    }
                }
                else -> throw RequestError("operand 1 'timeout' must be one of {string, number} but got ${v.typeName}", isTypeError = true)
            }
        }
    }
}

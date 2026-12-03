package rego4k.stdlib.http

import rego4k.stdlib.go.GoStrconv
import rego4k.stdlib.go.GoUrl
import rego4k.values.Str
import java.util.Base64

/**
 * The URL of a request of `http.send`, as Go's `http.NewRequest` reads it with `url.Parse`. It is public, because the
 * `http.send` builtins of `rego4k-builtins-stdlib-impure` and `rego4k-builtins-http4k-send` use it.
 *
 * The constructor is private, because the URL must pass the checks of Go. `parse` makes it.
 */
class RequestUrl private constructor(url: GoUrl.Url) {
    init {
        // Go's `removeEmptyPort`: a host that ends with ":" has no port.
        val host = url.host.bytes()
        if (host.lastOrNull() == ':'.code.toByte()) url.host = Str(host.copyOf(host.size - 1))
    }

    /** The scheme in lower case, for example `http`. */
    val scheme: String = url.scheme.value

    /** The host without the brackets of an IPv6 address and without the port, as Go's `URL.Hostname` gives it. */
    val hostname: String = url.hostname.value

    /** The port, or an empty string if the URL has no port. It has only digits, but it can be larger than 65535. */
    val port: String = url.port.value

    /** The escaped path, or `/` if it is empty, and the query. A request line has it. */
    val requestUri: String = url.requestUri().value

    /** The URL that the client sends: the scheme, the escaped host, the port and the [requestUri]. */
    val target: String = "$scheme://${url.escapedHost()}$requestUri"

    /** The URL as Go writes it in an error, with `***` in place of the password. */
    val text: String = url.redacted().value

    /** The `Referer` header of Go's client for a redirect from this URL: the URL without the user. */
    val referer: String = url.withoutUser().value

    /** The `Authorization` header that Go's client adds for the user of the URL, or null if the URL has no user. */
    val authorization: String? = if (!url.hasUser) null else {
        val credentials = url.username.bytes() + ':'.code.toByte() + (url.password ?: Str("")).bytes()
        "Basic ${Base64.getEncoder().encodeToString(credentials)}"
    }

    /**
     * The error of Go's client before it connects, or null. The transport sends only `http` and `https` requests, and
     * only to a host. The dialer needs a port from 0 to 65535.
     */
    val sendError: String? = when {
        scheme != "http" && scheme != "https" -> "unsupported protocol scheme ${GoStrconv.quote(scheme)}"
        url.host.value.isEmpty() -> "http: no Host in request URL"
        port.isNotEmpty() && (port.toIntOrNull() ?: Int.MAX_VALUE) > 65535 -> "dial tcp: address $port: invalid port"
        else -> null
    }

    /**
     * The message of Go's `url.Error` for a request with [method] to this URL, for example
     * `Get "ftp://h/": unsupported protocol scheme "ftp"`.
     */
    fun errorMessage(method: String, cause: String): String =
        "${method.take(1)}${method.drop(1).lowercase()} ${GoStrconv.quote(text)}: $cause"

    companion object {
        /**
         * The URL of the text [url]. It throws an [InvalidRequestException] with the message of Go, for example
         * `parse "http://a b": invalid character " " in host name`.
         */
        fun parse(url: String): RequestUrl = try {
            RequestUrl(GoUrl.parse(Str(url)))
        } catch (e: GoUrl.UrlError) {
            throw InvalidRequestException(e.message!!)
        }
    }
}

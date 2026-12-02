package rego4k.http4k.send

import org.http4k.core.HttpHandler
import org.http4k.core.Method
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status
import rego4k.http4k.go.GoStrconv
import rego4k.stdlib.http.InvalidRequestException
import rego4k.stdlib.http.RequestUrl
import rego4k.values.*
import java.net.URI
import java.net.URISyntaxException

/**
 * Sends [outgoing] to the handler, as OPA's `executeHTTPRequest` and Go's `http.Client` do, and gives the last response.
 * - **Failures.** The handler fails if it throws an exception, or if it gives a response with a client generated
 *   status, for example `Status.CONNECTION_REFUSED` from an http4k client. A failure is a [SendError.network].
 * - **Retries.** After a failure, the builtin tries again, up to `max_retry_attempts` times, after OPA's delays:
 *   0 ms before the first retry, then 160 ms, 256 ms, and 1.6 times more for each retry, up to 60 s. OPA adds a
 *   random part of ±20 % to each delay. The builtin does not do this, so that the delays are the same each time.
 * - **Redirects.** If `enable_redirect` is true, the builtin follows the redirects as Go does (see [redirect]).
 *   OPA has no limit, so it follows a loop of redirects until the time-out. The builtin stops at the 10th
 *   redirect, with the message of Go's usual limit.
 */
internal fun HttpHandler.exchange(outgoing: OutgoingRequest, obj: Obj): Response {
    val retries = maxRetryAttempts(obj)
    var failures = 0L
    while (true) {
        try {
            return follow(outgoing)
        } catch (e: SendError) {
            if (failures == retries) throw e
            Thread.sleep(retryDelayMillis(failures))
            failures++
        }
    }
}

/** OPA's `getNumberValFromReqObj` for `max_retry_attempts`: a number of retries, 0 if the field is not there. */
private fun maxRetryAttempts(obj: Obj): Long {
    val v = obj["max_retry_attempts"] ?: return 0
    return (v as? Num)?.toInt64OrNull()?.takeIf { it >= 0 }
        ?: throw SendError.plain("invalid value ${RegoText.format(v)} for field \"max_retry_attempts\"")
}

/** OPA's `util.DefaultBackoff` after the number of [failures] before this one, without the random part. */
private fun retryDelayMillis(failures: Long): Long {
    if (failures == 0L) return 0
    var millis = 100.0
    var n = failures
    while (millis < 60_000 && n > 0) { millis *= 1.6; n-- }
    return minOf(millis, 60_000.0).toLong()
}

/** The response to [outgoing], after the redirects if `enable_redirect` is true. This is Go's `Client.Do`. */
private fun HttpHandler.follow(outgoing: OutgoingRequest): Response {
    val first = outgoing.request
    val op = first.method.name.let { it.take(1) + it.drop(1).lowercase() }
    var request = first
    var url = outgoing.url
    var stripSensitiveHeaders = false
    var redirects = 0
    while (true) {
        val response = send(request, url, op)
        if (!outgoing.enableRedirect) return response
        val (method, includeBody) = redirectBehaviour(request.method, response.status) ?: return response
        val location = response.header("Location")?.takeIf { it.isNotEmpty() } ?: return response
        if (++redirects == MAX_REDIRECTS) throw SendError.network(op, location, "stopped after $MAX_REDIRECTS redirects")
        val reference = try {
            URI(location)
        } catch (e: URISyntaxException) {
            throw SendError.network(op, url.text, "failed to parse Location header ${GoStrconv.quote(location)}: ${e.message}")
        }
        val target = try {
            RequestUrl.parse(URI.create(request.uri.toString()).resolve(reference).toString())
        } catch (e: InvalidRequestException) {
            throw SendError.network(op, url.text, "failed to parse Location header ${GoStrconv.quote(location)}: ${e.message}")
        }
        if (!isDomainOrSubdomain(target.hostname, outgoing.url.hostname)) stripSensitiveHeaders = true
        request = redirect(first, url, target, method, includeBody, stripSensitiveHeaders, isRelative = !reference.isAbsolute)
        url = target
    }
}

private const val MAX_REDIRECTS = 10

/**
 * The method of the request that follows a response with [status], and whether the request has the body of the first
 * request. Null if the status is not a redirect. Go changes the method to `GET` after 301, 302 and 303, except for
 * `GET` and `HEAD`. It keeps the method and the body after 307 and 308.
 */
private fun redirectBehaviour(method: Method, status: Status): Pair<Method, Boolean>? = when (status.code) {
    301, 302, 303 -> (if (method == Method.GET || method == Method.HEAD) method else Method.GET) to false
    307, 308 -> method to true
    else -> null
}

/** Go's `isDomainOrSubdomain`: [sub] is [parent], or a subdomain of [parent]. */
private fun isDomainOrSubdomain(sub: String, parent: String): Boolean =
    sub == parent || (!sub.contains(':') && !sub.contains('%') && sub.endsWith(".$parent"))

/** The headers that Go does not send to a different domain after a redirect. */
private val SENSITIVE_HEADERS = setOf("authorization", "www-authenticate", "cookie", "cookie2", "proxy-authorization", "proxy-authenticate")

/** The headers about the body, which Go does not send after a redirect without the body. */
private val BODY_HEADERS = setOf("content-encoding", "content-language", "content-length", "content-location", "content-type")

/**
 * The request to [target] after a redirect from [last], as Go makes it:
 * - It has the headers of the [first] request. If a redirect went to a host that is not the host of [first] or one of
 *   its subdomains, it does not have the [SENSITIVE_HEADERS]. If it does not have the body, it does not have the
 *   [BODY_HEADERS].
 * - It has the `Host` header of [first] only if the `Location` is relative.
 * - Its `Referer` is the URL of [last] without the user, if [first] has no `Referer` and the redirect does not go from
 *   `https` to `http`.
 */
private fun redirect(
    first: Request, last: RequestUrl, target: RequestUrl, method: Method, includeBody: Boolean, stripSensitiveHeaders: Boolean, isRelative: Boolean,
): Request {
    val headers = first.headers.filter { (name, _) ->
        val lower = name.lowercase()
        !(stripSensitiveHeaders && lower in SENSITIVE_HEADERS) && !(!includeBody && lower in BODY_HEADERS) && (isRelative || lower != "host")
    }
    var request = Request(method, target.uri()).headers(headers)
    if (includeBody) request = request.body(first.body)
    val referer = when {
        last.scheme == "https" && target.scheme == "http" -> null
        request.header("Referer") != null -> null
        else -> last.referer
    }
    return if (referer == null) request else request.header("Referer", referer)
}

/**
 * The response of the handler to [request] for [url], or a [SendError.network] if the handler fails. As in Go, the
 * request fails before the handler if Go's client cannot send it (see [RequestUrl.sendError]).
 */
private fun HttpHandler.send(request: Request, url: RequestUrl, op: String): Response {
    url.sendError?.let { throw SendError.network(op, url.text, it) }
    val response = try {
        this(request)
    } catch (e: Exception) {
        throw SendError.network(op, url.text, e.message ?: e.javaClass.name)
    }
    if (response.status.clientGenerated) {
        throw SendError.network(op, url.text, response.status.description, isTimeout = response.status.code == Status.CLIENT_TIMEOUT.code)
    }
    return response
}

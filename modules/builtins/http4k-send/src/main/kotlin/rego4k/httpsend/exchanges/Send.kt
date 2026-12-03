package rego4k.httpsend.exchanges

import org.http4k.core.HttpHandler
import rego4k.builtins.contexts.BuiltinContext
import rego4k.builtins.BuiltinException
import rego4k.httpsend.go.GoError
import rego4k.httpsend.go.GoStrconv
import rego4k.values.*
import rego4k.optins.Rego4kVolatile

/** The fields of a request object of `http.send`. */
private val FIELDS = setOf(
    "method", "url", "body", "enable_redirect", "force_json_decode", "force_yaml_decode", "headers", "raw_body",
    "tls_use_system_certs", "tls_ca_cert", "tls_ca_cert_file", "tls_ca_cert_env_variable", "tls_client_cert",
    "tls_client_cert_file", "tls_client_cert_env_variable", "tls_client_key", "tls_client_key_file",
    "tls_client_key_env_variable", "tls_insecure_skip_verify", "tls_server_name", "timeout", "cache", "force_cache",
    "force_cache_duration_seconds", "raise_error", "caching_mode", "max_retry_attempts", "cache_ignored_headers",
)

/**
 * The result of `http.send` for the request object [request], with OPA's steps (`builtinHTTPSend`):
 * 1. If `raise_error` is not a boolean, the call raises an error.
 * 2. The request has only the [FIELDS], and it has `method` and `url`.
 * 3. If the [QueryCache] has the request, the call gives the cached outcome.
 * 4. The builtin sends the request to the [handler] (see [OutgoingRequest] and [exchange]).
 * 5. The builtin makes the response object (see [responseObject]).
 *
 * If a step fails, the call raises the error, or with `raise_error: false` it gives the error as an object (see [SendError]).
 */
@Rego4kVolatile fun BuiltinContext.send(handler: HttpHandler, request: Obj): Obj {
    val raiseError = when (val v = request["raise_error"]) {
        null -> true
        is Bool -> v.value
        else -> throw BuiltinException("invalid value for raise_error field")
    }
    return try {
        located { checkFields(request) }
        response(handler, request)
    } catch (e: SendError) {
        if (raiseError) throw e.raised
        e.result
    }
}

private fun BuiltinContext.response(handler: HttpHandler, request: Obj): Obj {
    val cache = QueryCache(this, request)
    located { checkCacheFields(request) }
    cache.get()?.let { return it }
    val response = try {
        handler.exchange(located { OutgoingRequest.of(request) }, request)
    } catch (e: SendError) {
        cache.putError(e)
        throw e
    }
    val forceJsonDecode = located { flag(request, "force_json_decode") }
    val forceYamlDecode = located { flag(request, "force_yaml_decode") }
    return responseObject(response, forceJsonDecode, forceYamlDecode).also {
        if (response.status.code in QueryCache.CACHEABLE_STATUS_CODES) cache.putResponse(it)
    }
}

/** The result of [block]. A [RequestError] of [block] becomes a [SendError.located] at the location of the call. */
private inline fun <T> BuiltinContext.located(block: () -> T): T = try {
    block()
} catch (e: RequestError) {
    throw SendError.located(location, e)
}

/** OPA's `validateHTTPRequestOperand`. */
private fun checkFields(request: Obj) {
    val invalid = request.keys.filter { (it as? Str)?.value !in FIELDS }
    if (invalid.isNotEmpty()) throw RequestError("operand 1 invalid request parameters(s): ${RegoText.format(SetV(invalid))}", isTypeError = true)
    val missing = listOf(Str("method"), Str("url")).filter { it !in request.keys }
    if (missing.isNotEmpty()) throw RequestError("operand 1 missing required request parameters(s): ${RegoText.format(SetV(missing))}", isTypeError = true)
}

/**
 * The checks of OPA's `useInterQueryCache`: `cache` and `force_cache` are booleans, and `force_cache` needs
 * `force_cache_duration_seconds`, an int32. The builtin has no cache across queries, so it does not use these fields.
 * OPA also has no such cache in `opa eval`.
 */
private fun checkCacheFields(request: Obj) {
    flag(request, "cache")
    if (!flag(request, "force_cache")) return
    val seconds = request["force_cache_duration_seconds"]
        ?: throw RequestError("'force_cache' set but 'force_cache_duration_seconds' parameter is missing")
    try {
        GoStrconv.checkInt32(RegoText.format(seconds))
    } catch (e: GoError) {
        throw RequestError(e.message!!)
    }
}

/** OPA's `getBoolValFromReqObj`: the boolean field [name], false if it is not there. */
private fun flag(request: Obj, name: String): Boolean = when (val v = request[name]) {
    null -> false
    is Bool -> v.value
    else -> throw RequestError("invalid value for \"$name\" field")
}

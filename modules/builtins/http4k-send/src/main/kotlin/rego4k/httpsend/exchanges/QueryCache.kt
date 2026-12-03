package rego4k.httpsend.exchanges

import rego4k.builtins.contexts.BuiltinContext
import rego4k.values.*
import rego4k.optins.Rego4kVolatile

/**
 * The cache of `http.send` for one query, as OPA's `httpSendCache`. An identical request in the same query gives the
 * same response or the same error, and the handler does not get it again. The cache is in [BuiltinContext.memo].
 */
@Rego4kVolatile class QueryCache(private val context: BuiltinContext, request: Obj) {
    private val memoKey = "http.send" to key(request)

    /** The cached response, or null if the cache has no outcome for the request. Throws the cached [SendError]. */
    fun get(): Obj? {
        val outcome = context.memo[memoKey] as Obj? ?: return null
        outcome["error"]?.let { throw SendError.of(it as Obj) }
        return outcome["response"] as Obj
    }

    fun putResponse(response: Obj) {
        context.memo[memoKey] = Obj.of("response" to response)
    }

    fun putError(error: SendError) {
        context.memo[memoKey] = Obj.of("error" to error.toValue())
    }

    companion object {
        /**
         * The status codes of the responses that the cache keeps, as in OPA (`cacheableHTTPStatusCodes`). The cache keeps
         * all errors.
         */
        val CACHEABLE_STATUS_CODES = setOf(200, 203, 204, 206, 300, 301, 404, 405, 410, 414, 501)

        /**
         * The key of [request] in the cache, as OPA's `getKeyFromRequest` makes it: the request object, without the
         * `headers` that `cache_ignored_headers` names, and with `cache_ignored_headers` set to null. Thus two requests
         * with different values of an ignored header get the same response.
         *
         * If `headers` is not an object, OPA 1.23.0 crashes. The builtin keeps the headers, and gives the error of the
         * headers later.
         */
        private fun key(request: Obj): Obj {
            val ignored = request["cache_ignored_headers"]
            val headers = request["headers"]
            if (ignored == null || headers == null) return request.with(Str("cache_ignored_headers"), Null)
            if (ignored !is Arr || ignored.items.any { it !is Str }) throw SendError.plain("cache_ignored_headers must be an array of strings")
            if (headers !is Obj) return request.with(Str("cache_ignored_headers"), Null)
            val kept = Obj(headers.entries.filter { it.key !in ignored.items }.map { it.key to it.value })
            return request.with(Str("headers"), kept).with(Str("cache_ignored_headers"), Null)
        }
    }
}

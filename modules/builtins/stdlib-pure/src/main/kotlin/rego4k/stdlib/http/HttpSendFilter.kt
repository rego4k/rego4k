package rego4k.stdlib.http

import rego4k.builtins.calls.CallFilter
import rego4k.builtins.calls.Hiding
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value

/**
 * What a record of a call of `http.send` may hold (see `CallFilter`). The record has the method and the URL of the
 * request, without the user, the query and the fragment of the URL. It has the status and the body of the response,
 * and the code of an error, without its message, because a message can hold the whole URL.
 *
 * A header is in the record only if its name is in [requestHeaders] or [responseHeaders]. The policy gets only these
 * response headers, and a read of another one by name stops the query. A request header comes from the policy, so the call
 * sends each one, and the record keeps only the allowed ones.
 *
 * Some headers normally hold a secret: `Authorization`, `Proxy-Authorization`, `Cookie` and `Set-Cookie`. If you allow
 * one of them by name, each reader of a record of the call, for example a signed decision or a log, gets the secret:
 * an API token or a session that they can use. Allow them only if the readers may use the secret, or if the server
 * gives no real secret.
 *
 * [dangerouslyRecordAllHeaders] puts each header of the request and of the response in the record, the secret ones too.
 * Turn it on only if each reader of the record may see each header, for example in a test.
 *
 * The filters cannot see what the path of a URL or a body holds. Some addresses have a secret in the path, for
 * example a webhook, and some responses have a token in the body. Give a call to such an address another filter.
 */
class HttpSendFilter(
    requestHeaders: Set<String> = emptySet(),
    responseHeaders: Set<String> = emptySet(),
    private val dangerouslyRecordAllHeaders: Boolean = false,
) : CallFilter {
    private val requestHeaders = requestHeaders.map { it.lowercase() }.toSet()
    private val responseHeaders = responseHeaders.map { it.lowercase() }.toSet()

    override fun args(args: List<Value>): List<Value> {
        val request = args[0] as? Obj ?: return listOf(Obj.EMPTY)
        val headers = (request["headers"] as? Obj)?.entries.orEmpty()
            .filter { (name, _) -> dangerouslyRecordAllHeaders || (name as? Str)?.value?.lowercase() in requestHeaders }
        return listOf(
            Obj(
                listOfNotNull(
                    request["method"]?.let { Str("method") to it },
                    (request["url"] as? Str)?.let { Str("url") to Str(withoutSecrets(it.value)) },
                    if (headers.isEmpty()) null else Str("headers") to Obj(headers.map { it.key to it.value }),
                ),
            ),
        )
    }

    override fun result(result: Value, hide: Hiding): Value {
        val response = result as? Obj ?: return result
        return Obj(
            response.entries.map { (key, value) ->
                key to when {
                    key == Str("headers") && value is Obj && !dangerouslyRecordAllHeaders ->
                        hide.keep(value, value.keys.filter { (it as? Str)?.value?.lowercase() in responseHeaders }.toSet())
                    key == Str("error") && value is Obj -> hide.keep(value, setOf(Str("code")))
                    else -> value
                }
            },
        )
    }

    companion object {
        /** The [url] without its user, its query and its fragment, which can hold a password or a token. */
        fun withoutSecrets(url: String): String {
            val beforeQuery = url.substringBefore('#').substringBefore('?')
            val scheme = beforeQuery.indexOf("://").takeIf { it >= 0 } ?: return beforeQuery
            val rest = beforeQuery.substring(scheme + 3)
            val authority = rest.substringBefore('/')
            return beforeQuery.substring(0, scheme + 3) + authority.substringAfterLast('@') + rest.substring(authority.length)
        }
    }
}

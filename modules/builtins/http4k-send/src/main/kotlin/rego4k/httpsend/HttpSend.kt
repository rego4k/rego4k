@file:JvmName("HttpSendBuiltins")

package rego4k.httpsend

import org.http4k.core.HttpHandler
import rego4k.builtins.Builtin
import rego4k.builtins.Builtins
import rego4k.builtins.obj
import rego4k.httpsend.exchanges.send
import rego4k.stdlib.http.HttpSendFilter
import rego4k.types.ScalarType
import rego4k.types.Type

/**
 * The `http.send` builtin, which sends each request of a policy to [handler]. It replaces the `http.send` of
 * `Builtins.Impure.stdlib`, which uses `java.net.http`. Add it after `Builtins.Impure.stdlib`, because a later builtin replaces an
 * earlier builtin with the same name. `Builtins.Pure.stdlib(regex)` has no `http.send`, because the builtin is impure.
 *
 * A test can give an in-memory handler. Then a policy that calls `http.send` runs in the same process, with no network:
 * ```
 * val users = routes("/users/{id}" bind GET to { Response(OK).header("Content-Type", "application/json").body("""{"admin": true}""") })
 * val rego = Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.httpSend(users))
 * ```
 * A production engine can give an http4k client, with filters for authentication, time-outs and metrics:
 * ```
 * val client = ClientFilters.BearerAuth(token).then(JavaHttpClient(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build()))
 * val rego = Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.yaml + Builtins.httpSend(client))
 * ```
 *
 * The builtin gives the same results as OPA's `http.send`: the same response object, the same errors and messages, the
 * same redirects and retries, and the same response for the same request in one query. These fields of the request
 * object need a network client, so the handler decides them:
 * - `tls_*`: the handler has its own TLS configuration. The builtin examines the types of these fields, as OPA does, but
 *   it does not read the certificates, the files or the environment variables that they name.
 * - `timeout`: the handler has its own time-outs. The builtin examines the syntax of the field, but it does not use it.
 *   An http4k client gives a time-out as `Status.CLIENT_TIMEOUT`, and the builtin then gives OPA's error of a time-out.
 * - `cache`, `force_cache`, `force_cache_duration_seconds` and `caching_mode`: the builtin has no cache across queries,
 *   as `opa eval` has none. To cache responses across queries, give the handler a caching filter.
 *
 * The builtin is impure ([Builtin.Impure]): its result depends on the handler, not only on its arguments. Thus a query
 * that calls it can be reproduced only from a record of the calls, which holds what [HttpSendFilter] allows, and a pure
 * `Rego` rejects it. See "A query result can be reproduced" in `site/content/pages/builtins.md`.
 */
fun Builtins.Companion.httpSend(handler: HttpHandler): Builtins = Builtins.of(
    Builtin.Impure("http.send", Type.function("request" to Type.objectOf(ScalarType.STRING, Type.ANY), result = "response" to Type.objectOf(Type.ANY, Type.ANY)), calls = setOf("yaml.unmarshal"), record = HttpSendFilter(), description = "Returns a HTTP response to the given HTTP request.") { args ->
        send(handler, args.obj(0))
    },
)

/** The `http.send` builtin backed by an http4k [handler], for callers that do not use Kotlin companion extensions. */
fun httpSend(handler: HttpHandler): Builtins = Builtins.httpSend(handler)

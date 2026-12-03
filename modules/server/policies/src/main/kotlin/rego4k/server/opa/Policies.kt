package rego4k.server.opa

import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.NOT_FOUND
import org.http4k.lens.Path
import rego4k.server.api.errors.ApiError
import rego4k.server.bundles.HostedPolicy
import rego4k.values.*
import rego4k.optins.Rego4kVolatile

/** The ID of a policy module in the path of the Policy API, for example `default/authz/policy.rego`. */
@Rego4kVolatile val policyId = Path.of("id", "The ID of a policy module: the name of the bundle, then the path of the module in the bundle")

/**
 * OPA's Policy API for the modules of a bundle, read only. The ID of a module is the name of its bundle, then its path
 * in the bundle, as OPA names the modules of a bundle: `default/authz/policy.rego`.
 * - `GET /v1/policies` gives `{"result": [{"id": ..., "raw": ...}]}`, and `GET /v1/policies/{id}` gives one module.
 *   OPA also gives `ast`, the JSON of the compiled module. rego4k does not.
 * - A bundle owns all its paths, so OPA refuses a write: `PUT` of any module, and `DELETE` of a module that exists, get
 *   400 with `all paths owned by bundle "default"`.
 */
@Rego4kVolatile object Policies {
    fun list(policy: HostedPolicy, request: Request): Response =
        Responses.write(Obj.of("result" to Arr(policy.bundle.modules.keys.map { module(policy, it.value) })), Options(request).pretty)

    fun get(policy: HostedPolicy, id: String, request: Request): Response =
        Responses.write(Obj.of("result" to module(policy, path(policy, id) ?: throw notFound(id))), Options(request).pretty)

    fun put(policy: HostedPolicy): Response = throw owned(policy)

    fun delete(policy: HostedPolicy, id: String): Response = throw if (path(policy, id) == null) notFound(id) else owned(policy)

    /** The JSON of the module at the [path] of the bundle. */
    private fun module(policy: HostedPolicy, path: String): Value {
        val source = policy.bundle.modules.entries.single { it.key.value == path }.value.source
        return Obj.of("id" to Str("${policy.name}/$path"), "raw" to Str(source))
    }

    /** The path in the bundle of the module with the [id], or null if the bundle has no such module. */
    private fun path(policy: HostedPolicy, id: String): String? =
        id.removePrefix("${policy.name}/").takeIf { path -> id.startsWith("${policy.name}/") && policy.bundle.modules.keys.any { it.value == path } }

    private fun notFound(id: String) = ApiError(NOT_FOUND, ApiError.NOT_FOUND, "storage_not_found_error: policy id \"$id\"")

    private fun owned(policy: HostedPolicy) = ApiError(BAD_REQUEST, ApiError.INVALID_PARAMETER, "all paths owned by bundle \"${policy.name}\"")
}

package rego4k.server.signing

import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.lens.Query
import rego4k.optins.Rego4kVolatile
import rego4k.server.api.errors.ApiError
import rego4k.signing.verifier.inclusions.Inclusion

/**
 * The values that the signed decisions of a server can include next to their SHA-256 (see `IncludedValues`). A
 * request asks for values with the query parameter `include`, for example `?include=input,policy`. A request with no
 * parameter gets the [default] values. By default, a server includes no values: each decision has only the SHA-256 of
 * the input, of the data and of the policy.
 *
 * - [allowInputInAttestations]: a request can ask for the input. The caller sent the input, so this is not dangerous for
 *   the caller. Turn it on if the readers of a decision may see the input.
 * - [dangerouslyAllowPolicyInAttestations]: a request can ask for the source of the policy, the `.rego` files and the
 *   `.manifest` of the bundle. Each caller of the route, and each later reader of a decision, then sees the whole policy:
 *   its rules, its exceptions, and each name, limit or address that the Rego holds. Turn it on only if the policy is not
 *   confidential, for example an open-source policy or a demo.
 * - [dangerouslyAllowDataInAttestations]: a request can ask for the data that the query got, the whole data document.
 *   Each caller of the route, and each later reader of a decision, then sees all of the data: for example the lists of
 *   users, the limits, or the keys and tokens in the data files. A caller can also ask for a decision only to read the
 *   data. Turn it on only if each caller may see all of the data, or if the data holds nothing secret.
 * - [dangerouslyAllowCallsInAttestations]: the server records the calls of impure builtins of each query, for example
 *   `http.send`, and a request can ask for the record. The policy then gets only what the record holds (see
 *   `CallFilter`), and a decision with the record can be reproduced. A server sends requests with its own credentials,
 *   so each caller of the route, and each later reader of a decision, sees what those requests got: for example a
 *   response body of an internal service. The default filters never record an `Authorization` header, a cookie, the
 *   query of a URL or the key of a signed token. Turn it on only if each caller may see the responses of the services
 *   that the policies call.
 * - [default]: the values of a decision for a request with no parameter `include`. A server allows each of them.
 *
 * If [default] has an item that the server does not allow, the constructor throws an [IllegalArgumentException].
 */
class Inclusions @JvmOverloads constructor(
    val allowInputInAttestations: Boolean = false,
    val dangerouslyAllowPolicyInAttestations: Boolean = false,
    val dangerouslyAllowDataInAttestations: Boolean = false,
    val default: Set<Inclusion> = emptySet(),
    val dangerouslyAllowCallsInAttestations: Boolean = false,
) {
    /** The items that a request can ask for. */
    val allowed: Set<Inclusion> = listOfNotNull(
        Inclusion.INPUT.takeIf { allowInputInAttestations },
        Inclusion.DATA.takeIf { dangerouslyAllowDataInAttestations },
        Inclusion.POLICY.takeIf { dangerouslyAllowPolicyInAttestations },
        Inclusion.CALLS.takeIf { dangerouslyAllowCallsInAttestations },
    ).toSet()

    init {
        val refused = default - allowed
        require(refused.isEmpty()) { "the server does not allow ${names(refused)}, so a decision cannot include it by default. ${OPTIONS}" }
    }

    /**
     * The items for a request whose query parameter `include` is [requested], or the [default] if it is null. An empty
     * text asks for no values. If the text has an item that is not known, or that the server does not allow, this
     * function throws an [ApiError] with the status 400 and the code `invalid_parameter`.
     */
    fun of(requested: String?): Set<Inclusion> {
        if (requested == null) return default
        val items = try {
            Inclusion.parse(requested)
        } catch (e: IllegalArgumentException) {
            throw ApiError(BAD_REQUEST, ApiError.INVALID_PARAMETER, "include: ${e.message}")
        }
        val refused = items - allowed
        if (refused.isNotEmpty()) {
            val allows = if (allowed.isEmpty()) "It includes no values" else "It allows only ${names(allowed)}"
            throw ApiError(BAD_REQUEST, ApiError.INVALID_PARAMETER, "include: the server does not include ${names(refused)} in a signed decision. $allows")
        }
        return items
    }

    private companion object {
        const val OPTIONS = "The options are allowInputInAttestations, dangerouslyAllowPolicyInAttestations, dangerouslyAllowDataInAttestations and dangerouslyAllowCallsInAttestations"

        /** The ids of [items], for example `input and policy`. */
        fun names(items: Set<Inclusion>): String {
            val ids = Inclusion.entries.filter { it in items }.map { it.id }
            return if (ids.size == 1) ids[0] else ids.dropLast(1).joinToString(", ") + " and " + ids.last()
        }
    }
}

/** The query parameter `include` of a signed decision: the items whose values the decision includes (see [Inclusions]). */
@Rego4kVolatile val include = Query.optional(
    "include",
    "The values that the signed decision includes next to their SHA-256, with a comma between them: input, data, policy and calls. " +
        "An empty value includes no values. Without the parameter, the decision includes the default values of the server. " +
        "A server refuses an item that it does not allow (400).",
)

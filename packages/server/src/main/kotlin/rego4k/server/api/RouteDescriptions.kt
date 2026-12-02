package rego4k.server.api

import org.http4k.contract.RouteMetaDsl
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.INTERNAL_SERVER_ERROR
import org.http4k.core.Status.Companion.OK
import rego4k.ast.sources.Location
import rego4k.errors.RegoException
import rego4k.server.api.errors.ApiError
import rego4k.server.api.errors.ErrorBody
import rego4k.server.api.errors.errorBody
import rego4k.values.*

// The descriptions of the routes in the OpenAPI description, with an example of each body.

/** The health check. */
internal fun RouteMetaDsl.describeHealth() {
    summary = "The health of the server: {}"
    returning(OK, document to Obj.EMPTY)
}

/** The list of the bundles. */
internal fun RouteMetaDsl.describeBundles() {
    summary = "The bundles of the server, with the revision and the hash of each bundle"
    description = "The hash is the policy of a signed decision. The default bundle is at the paths of OPA's API, and each bundle is at /bundles/{name}."
    returning(OK, bundleList to BundleList(listOf(BundleSummary("default", "r1", "9a1c..."), BundleSummary("billing", "2026-12-01", "4413..."))))
}

/** The Data API. */
internal fun RouteMetaDsl.describeData() {
    summary = "Evaluate the document at the path, with the input"
    description = "As OPA's Data API. The response is {} if the document is undefined. With no input, it has a warning. $PROVIDED"
    queries += providedParameter
    receiving(dataRequest to EXAMPLE_INPUT)
    returning(OK, document to Obj.of("result" to Bool.TRUE))
    describeErrors()
}

/** The Query API. */
internal fun RouteMetaDsl.describeQuery() {
    summary = "Evaluate a Rego query, with the input"
    description = "As OPA's Query API. The result has the bindings of the vars of each solution, or it is {} if there is none. $PROVIDED"
    queries += providedParameter
    receiving(queryRequest to QueryRequest("x := input.user", EXAMPLE_INPUT.input))
    returning(OK, document to Obj.of("result" to Arr(listOf(Obj.of("x" to Str("alice"))))))
    describeErrors()
}

/** The signed decisions. */
internal fun RouteMetaDsl.describeSigned() {
    summary = "Evaluate the document at the path, with the input, and sign the decision"
    description = "The response is a DSSE envelope with an in-toto Statement v1 about the decision. It names the principal of " +
        "the caller. A signed decision needs an input. The server does not sign the decision of a query that called an impure builtin."
    receiving(dataRequest to EXAMPLE_INPUT)
    returning(OK, envelope to EXAMPLE_ENVELOPE)
    describeErrors()
}

/** The errors of OPA's REST API: an error in the request, and an error in the server. */
private fun RouteMetaDsl.describeErrors() {
    returning(BAD_REQUEST, errorBody to ErrorBody.of(ApiError.of(RegoException.parse(Location("", 1, 6), "unexpected eof token"))))
    returning(
        INTERNAL_SERVER_ERROR,
        errorBody to ErrorBody.of(ApiError.of(RegoException(RegoException.CONFLICT, "complete rules must not produce multiple outputs", Location("authz/policy.rego", 7, 1)))),
    )
}

/** The description of the query parameter `provided`. */
private const val PROVIDED = "With provided=true, the response also has provided: the provided values that the query read, " +
    """in the form of a signed decision, for example {"result": true, "provided": {"time": "2026-12-01T10:00:00Z", "zoneData": "2026e"}}."""

private val EXAMPLE_INPUT = DataRequest(Obj.of("user" to Str("alice")))

/** A signed decision, shortened. */
private const val EXAMPLE_ENVELOPE = """{"payloadType":"application/vnd.in-toto+json","payload":"eyJfdHlwZSI6Imh0dHBzOi8vaW4tdG90by5pby9TdGF0ZW1lbnQvdjEi...",""" +
    """"signatures":[{"keyid":"decisions-2026","sig":"MEUCIQD...","x5c":["MIIBszCCAVmgAwIBAgI...","MIIBjDCCATKgAwIBAgI..."]}]}"""

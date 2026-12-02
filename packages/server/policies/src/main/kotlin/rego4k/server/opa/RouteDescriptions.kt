package rego4k.server.opa

import org.http4k.contract.RouteMetaDsl
import org.http4k.core.Status.Companion.OK
import rego4k.server.api.QueryRequest
import rego4k.server.api.describeErrors
import rego4k.server.api.document
import rego4k.server.api.queryRequest
import rego4k.server.api.receivingDataRequest
import rego4k.values.*

// The descriptions of the routes of OPA's REST API in the OpenAPI description, with an example of each body.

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
    receivingDataRequest()
    returning(OK, document to Obj.of("result" to Bool.TRUE))
    describeErrors()
}

/** The Query API. */
internal fun RouteMetaDsl.describeQuery() {
    summary = "Evaluate a Rego query, with the input"
    description = "As OPA's Query API. The result has the bindings of the vars of each solution, or it is {} if there is none. $PROVIDED"
    queries += providedParameter
    receiving(queryRequest to QueryRequest("x := input.user", Obj.of("user" to Str("alice"))))
    returning(OK, document to Obj.of("result" to Arr(listOf(Obj.of("x" to Str("alice"))))))
    describeErrors()
}

/** The description of the query parameter `provided`. */
private const val PROVIDED = "With provided=true, the response also has provided: the provided values that the query read, " +
    """in the form of a signed decision, for example {"result": true, "provided": {"time": "2026-12-01T10:00:00Z", "zoneData": "2026e"}}."""

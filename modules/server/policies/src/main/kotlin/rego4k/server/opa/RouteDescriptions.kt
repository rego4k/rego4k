package rego4k.server.opa

import rego4k.encodings.JsonReader
import rego4k.partial.PartialOptions
import rego4k.server.api.CompileRequest
import rego4k.server.api.compileRequest
import org.http4k.contract.RouteMetaDsl
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.NOT_FOUND
import org.http4k.core.Status.Companion.OK
import rego4k.server.api.QueryRequest
import rego4k.server.api.describeErrors
import rego4k.server.api.document
import rego4k.server.api.queryRequest
import rego4k.server.api.receivingDataRequest
import rego4k.values.*
import rego4k.optins.Rego4kVolatile

// The descriptions of the routes of OPA's REST API in the OpenAPI description, with an example of each body.

/** The health check. */
@Rego4kVolatile fun RouteMetaDsl.describeHealth() {
    summary = "The health of the server: {}"
    description = "rego4k reads each bundle before it serves, so the server is always healthy. It accepts the parameters of OPA."
    queries += listOf(bundlesParameter, pluginsParameter, excludePluginParameter)
    returning(OK, document to Obj.EMPTY)
}

/** The list of the bundles. */
@Rego4kVolatile fun RouteMetaDsl.describeBundles() {
    summary = "The bundles of the server, with the revision and the hash of each bundle"
    description = "The hash is the policy of a signed decision. The default bundle is at the paths of OPA's API, and each bundle is at /bundles/{name}."
    returning(OK, bundleList to BundleList(listOf(BundleSummary("default", "r1", "9a1c..."), BundleSummary("billing", "2026-12-01", "4413..."))))
}

/** The `POST` form of the Data API. */
@Rego4kVolatile fun RouteMetaDsl.describeDataPost() {
    summary = "Evaluate the document at the path, with the input of the body"
    description = "As OPA's Data API. The response is {} if the document is undefined. With no input, it has a warning. $PROVIDED"
    evaluationParameters()
    queries += provenanceParameter
    receivingDataRequest()
    returning(OK, document to Obj.of("result" to Bool.TRUE))
    describeErrors()
}

/** The `GET` form of the Data API. */
@Rego4kVolatile fun RouteMetaDsl.describeDataGet() {
    summary = "Evaluate the document at the path, with the input of the parameter input"
    description = "As OPA's Data API. The response is {} if the document is undefined. $PROVIDED"
    queries += inputParameter
    evaluationParameters()
    queries += provenanceParameter
    returning(OK, document to Obj.of("result" to Bool.TRUE))
    describeErrors()
}

/** The `POST` form of the Query API. */
@Rego4kVolatile fun RouteMetaDsl.describeQueryPost() {
    summary = "Evaluate a Rego query, with the input"
    description = "As OPA's Query API. The result has the bindings of the vars of each solution, or it is {} if there is none. $PROVIDED"
    evaluationParameters()
    receiving(queryRequest to QueryRequest("x := input.user", Obj.of("user" to Str("alice"))))
    returning(OK, document to QUERY_RESULT)
    describeErrors()
}

/** The `GET` form of the Query API. */
@Rego4kVolatile fun RouteMetaDsl.describeQueryGet() {
    summary = "Evaluate the Rego query of the parameter q"
    description = "As OPA's Query API. The query has no input. $PROVIDED"
    queries += queryParameter
    evaluationParameters()
    returning(OK, document to QUERY_RESULT)
    describeErrors()
}

/** The Compile API. */
@Rego4kVolatile fun RouteMetaDsl.describeCompilePost() {
    summary = "Evaluate a Rego query partially, with unknown documents"
    description = "As OPA's Compile API. The documents at the unknowns (by default input) are unknown. The result has the residual " +
        "queries and the support modules, as OPA's AST JSON. The options are disableInlining and nondeterministicBuiltins. " +
        "rego4k's partial evaluator has no trace, so the parameter explain gives no explanation."
    queries += listOf(prettyParameter, explainParameter, metricsParameter, instrumentParameter)
    receiving(compileRequest to CompileRequest("data.authz.allow == true", Obj.of("user" to Str("alice")), listOf("input.document"), PartialOptions(disableInlining = listOf("data.authz.is_admin"))))
    returning(OK, document to COMPILE_RESULT)
    describeErrors()
}

/** OPA's result of the Compile API for the query `input.document.owner == "alice"`. */
private val COMPILE_RESULT = JsonReader.parse(
    """{"result": {"queries": [[{"index": 0, "terms": [{"type": "ref", "value": [{"type": "var", "value": "eq"}]},
        {"type": "ref", "value": [{"type": "var", "value": "input"}, {"type": "string", "value": "document"}, {"type": "string", "value": "owner"}]},
        {"type": "string", "value": "alice"}]}]]}}""",
)

/** The list of the modules of the Policy API. */
@Rego4kVolatile fun RouteMetaDsl.describePolicies() {
    summary = "The modules of the bundle"
    description = "As OPA's Policy API. The ID of a module is the name of the bundle and the path of the module. OPA also gives the AST."
    queries += prettyParameter
    returning(OK, document to Obj.of("result" to Arr(listOf(EXAMPLE_MODULE))))
}

/** A module of the Policy API. */
@Rego4kVolatile fun RouteMetaDsl.describePolicy() {
    summary = "A module of the bundle"
    description = "As OPA's Policy API. The ID is the name of the bundle and the path of the module, for example default/authz/policy.rego."
    queries += prettyParameter
    returning(OK, document to Obj.of("result" to EXAMPLE_MODULE))
    returning(NOT_FOUND, document to Obj.of("code" to Str("resource_not_found"), "message" to Str("storage_not_found_error: policy id \"default/x.rego\"")))
}

/** A new or changed module of the Policy API, which a server of bundles refuses. */
@Rego4kVolatile fun RouteMetaDsl.describePolicyPut() {
    summary = "Refused: a bundle owns all the paths"
    description = "As OPA with a bundle: each write gets 400."
    queries += prettyParameter
    returning(BAD_REQUEST, document to OWNED)
}

/** A delete of a module of the Policy API, which a server of bundles refuses. */
@Rego4kVolatile fun RouteMetaDsl.describePolicyDelete() {
    summary = "Refused: a bundle owns all the paths"
    description = "As OPA with a bundle: a delete of a module gets 400, and a delete of a module that does not exist gets 404."
    queries += prettyParameter
    returning(BAD_REQUEST, document to OWNED)
    returning(NOT_FOUND, document to Obj.of("code" to Str("resource_not_found"), "message" to Str("storage_not_found_error: policy id \"default/x.rego\"")))
}

private val OWNED = Obj.of("code" to Str("invalid_parameter"), "message" to Str("all paths owned by bundle \"default\""))

/** The parameters of an evaluation of the Data API and the Query API. */
private fun RouteMetaDsl.evaluationParameters() {
    queries += listOf(prettyParameter, explainParameter, metricsParameter, instrumentParameter, strictParameter, providedParameter)
}

private val QUERY_RESULT = Obj.of("result" to Arr(listOf(Obj.of("x" to Str("alice")))))

private val EXAMPLE_MODULE = Obj.of("id" to Str("default/authz/policy.rego"), "raw" to Str("package authz\n\nallow if input.user == \"alice\"\n"))

/** The description of the query parameter `provided`. */
private const val PROVIDED = "With provided=true, the response also has provided: the provided values that the query read, " +
    """in the form of a signed decision, for example {"result": true, "provided": {"time": "2026-12-01T10:00:00Z", "zoneData": "2026e"}}."""

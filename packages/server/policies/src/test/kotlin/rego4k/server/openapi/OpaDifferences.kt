package rego4k.server.openapi

import rego4k.server.openapi.OpenApiCompatibilityTest.Difference.Missing
import rego4k.server.openapi.OpenApiCompatibilityTest.Difference.Parameter
import rego4k.server.openapi.OpenApiCompatibilityTest.Difference.Response
import rego4k.server.openapi.OpenApiCompatibilityTest.Operation

private val DATA_GET = Operation("get", "/v1/data/{path}")
private val DATA_POST = Operation("post", "/v1/data/{path}")
private val QUERY_GET = Operation("get", "/v1/query")
private val QUERY_POST = Operation("post", "/v1/query")
private val HEALTH = Operation("get", "/health")

/** A bundle owns all the paths of a server of bundles. OPA 1.23.0 then refuses each write with 400. */
private const val READ_ONLY = "rego4k serves bundles, and has no store to write. With a bundle, OPA 1.23.0 answers a write " +
    "with 400 \"all paths owned by bundle\". rego4k has no route, so a write gets 404"

/** The parts of OPA's REST API that rego4k does not copy. */
private const val OUT_OF_SCOPE = "rego4k does not copy this part of OPA's REST API"

/** The differences of rego4k from OPA's community OpenAPI description, each with its reason. */
internal val DIFFERENCES: List<OpenApiCompatibilityTest.Difference> = listOf(
    Missing(Operation("put", "/v1/data/{path}"), READ_ONLY),
    Missing(Operation("patch", "/v1/data/{path}"), READ_ONLY),
    Missing(Operation("delete", "/v1/data/{path}"), READ_ONLY),
    Missing(Operation("put", "/v1/policies/{id}"), READ_ONLY),
    Missing(Operation("delete", "/v1/policies/{id}"), READ_ONLY),
    Missing(Operation("post", "/"), "$OUT_OF_SCOPE: the default decision of `POST /`"),
    Missing(Operation("post", "/v0/data/{path}"), "$OUT_OF_SCOPE: the v0 Data API"),
    Missing(Operation("post", "/v1/compile"), "$OUT_OF_SCOPE: partial evaluation"),
    Missing(Operation("get", "/v1/config"), "$OUT_OF_SCOPE: the configuration of OPA"),
    Missing(DATA_GET, "Not done yet: the GET form of the Data API"),
    Missing(QUERY_GET, "Not done yet: the GET form of the Query API"),
    Missing(Operation("get", "/v1/policies"), "Not done yet: the Policy API"),
    Missing(Operation("get", "/v1/policies/{id}"), "Not done yet: the Policy API"),
    Parameter(DATA_POST, "query provided", true, "rego4k gives the provided values that the query read. OPA ignores the parameter"),
    Parameter(QUERY_POST, "query provided", true, "rego4k gives the provided values that the query read. OPA ignores the parameter"),
    Parameter(DATA_POST, "query pretty", false, "Not done yet"),
    Parameter(DATA_POST, "query provenance", false, "Not done yet"),
    Parameter(DATA_POST, "query explain", false, "Not done yet"),
    Parameter(DATA_POST, "query metrics", false, "Not done yet"),
    Parameter(DATA_POST, "query instrument", false, "Not done yet"),
    Parameter(QUERY_POST, "query pretty", false, "Not done yet"),
    Parameter(QUERY_POST, "query explain", false, "Not done yet"),
    Parameter(QUERY_POST, "query metrics", false, "Not done yet"),
    Parameter(HEALTH, "query bundles", false, "Not done yet"),
    Parameter(HEALTH, "query plugins", false, "Not done yet"),
    Parameter(HEALTH, "query exclude-plugin", false, "Not done yet"),
    Response(QUERY_POST, "501", false, "OPA 1.23.0 gives no 501 on this route. The contract cases show its codes"),
    Response(HEALTH, "500", false, "rego4k reads each bundle before it serves, so it is always healthy"),
)

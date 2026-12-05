package rego4k.fuzz.rest

import rego4k.fuzz.targets.Case
import kotlin.random.Random

/** The HTTP methods that carry a body. The other methods send no body, as `java.net.http` requires. */
val BODY_METHODS = setOf("POST", "PUT", "PATCH")

/** A request of the REST target: the [method], the [path] with its query string, and the [body] of the request. */
class RestCase(override val name: String, val method: String, val path: String, val body: String?) : Case {
    override val size get() = path.length + (body?.length ?: 0)
    override val text get() = "name: $name\nmethod: $method\npath: $path\nbody: ${body?.let { if (it.length > 200) "${it.take(200)}... (${it.length} chars)" else it } ?: "none"}\n"
}

/**
 * Makes a random request for the REST target. The request has one of the shapes of OPA's REST API: the health check,
 * the Data API, the Query API, the Compile API, the Policy API or a bundle, and also a request with a wrong method, an
 * odd path, or random parts. Each shape fills its parts from valid and broken values, so that a Data or Query request
 * often has a broken input or query. Thus the target reaches the routes of the API, and examines how each engine rejects
 * a broken request.
 */
fun restRequest(name: String, rng: Random): RestCase {
    fun one(vararg values: String) = values.random(rng)
    val (method, path, body) = when (rng.nextInt(11)) {
        0 -> Triple("GET", "/health", null)
        // The Data API, GET: the input is a query parameter.
        1 -> Triple("GET", dataPath(rng) + "?" + one(VALID_INPUT, BROKEN_INPUT) + extra(rng, hasQuery = true), null)
        // The Data API, POST: the input is in the body.
        2 -> Triple("POST", dataPath(rng) + extra(rng, hasQuery = false), DATA_BODIES.random(rng))
        // The Query API, GET: the query is the parameter `q`.
        3 -> Triple("GET", "/v1/query?" + one(*Q_PARAMS) + extra(rng, hasQuery = true), null)
        // The Query API, POST: the query is in the body.
        4 -> Triple("POST", "/v1/query" + extra(rng, hasQuery = false), QUERY_BODIES.random(rng))
        5 -> Triple("POST", "/v1/compile", COMPILE_BODIES.random(rng))
        6 -> Triple("GET", one("/v1/policies", "/v1/policies/policy.rego", "/v1/policies/missing"), null)
        7 -> Triple("GET", one("/bundles", "/bundles/default/v1/data/authz/allow", "/bundles/missing/v1/data"), null)
        // A real path with a method that no route uses.
        8 -> Triple(one("PUT", "DELETE", "PATCH", "HEAD", "OPTIONS"), one("/v1/data/authz/allow", "/v1/query", "/health", "/v1/policies/policy.rego"), DATA_BODIES.random(rng))
        // An odd or encoded path.
        9 -> Triple(METHODS.random(rng), ODD_PATHS.random(rng), if (rng.nextBoolean()) DATA_BODIES.random(rng) else null)
        // Random parts.
        else -> Triple(METHODS.random(rng), dataPath(rng) + extra(rng, hasQuery = false), BODIES.random(rng))
    }
    return RestCase(name, method, path, if (method in BODY_METHODS) body else null)
}

private fun dataPath(rng: Random) = listOf("/v1/data", "/v1/data/authz", "/v1/data/authz/allow", "/v1/data/authz/big", "/v1/data/nothing/here").random(rng)

/** Zero or one extra query parameter. It starts with `&` if the path already has a query ([hasQuery]), else with `?`. */
private fun extra(rng: Random, hasQuery: Boolean): String {
    val parameter = listOf("", "pretty=true", "pretty", "metrics=true", "explain=full", "provenance=true", "strict-builtin-errors=true", "x=".repeat(200)).random(rng)
    return if (parameter.isEmpty()) "" else (if (hasQuery) "&" else "?") + parameter
}

private val METHODS = listOf("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS", "HEAD")

// The input as a query parameter, valid and broken. The valid value is `{"user": "alice"}`.
private const val VALID_INPUT = "input=%7B%22user%22%3A%22alice%22%7D"
private const val BROKEN_INPUT = "input=notjson"

// The parameter `q` of the Query API, GET: a valid query, a broken query, an empty query, and no `q` at all.
private val Q_PARAMS = arrayOf("q=data.authz.allow", "q=data.authz.big", "q=1%20%2B%201", "q=%7Bbroken", "q=", "notq=1")

private val DATA_BODIES = arrayOf(
    null, "", "{}", """{"input": {"user": "alice"}}""", """{"input": {"nums": [1, 2, 3]}}""",
    "{", "not json", """{"input": }""", """{"input": true}""", """{"input": {"blob": "${"x".repeat(100_000)}"}}""",
)

private val QUERY_BODIES = arrayOf(
    "", "{}", """{"query": "data.authz.allow"}""", """{"query": "1 + 1"}""",
    """{"query": "data.authz.allow", "input": {"user": "bob"}}""", """{"query": "{broken"}""",
    """{"query": 123}""", "not json", "{",
)

private val COMPILE_BODIES = arrayOf(
    "", "{}", """{"query": "data.authz.allow", "unknowns": ["input"]}""", """{"query": "input.x == 1", "unknowns": ["input"]}""",
    """{"query": "{broken", "unknowns": ["input"]}""", """{"query": "data.authz.allow", "unknowns": "input"}""", "not json",
)

private val ODD_PATHS = listOf(
    "/", "/v1//data", "/v1/data/%2e%2e/%2e%2e", "/v1/data/a%20b", "/V1/DATA/AUTHZ", "/v2/data", "/metrics",
    "/v1/data/" + "a/".repeat(60), "/v1/data/authz/allow/extra/segments", "/openapi.json",
)

private val BODIES = arrayOf(
    null, "", "{}", "null", "[1,2,3]", "123", "true", "not json", "{", "[".repeat(1_000) + "]".repeat(1_000),
)

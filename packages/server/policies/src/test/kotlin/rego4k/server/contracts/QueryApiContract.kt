package rego4k.server.contracts

import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.INTERNAL_SERVER_ERROR
import org.http4k.core.Status.Companion.OK
import rego4k.server.contracts.ContractCase.Companion.error
import rego4k.server.contracts.ContractCase.Companion.json

/** OPA's contract for the Query API and the health check, on the bundle of the tests. */
object QueryApiContract {
    private fun post(body: String? = null, parameters: String = "") =
        Request(POST, "/v1/query$parameters").let { if (body == null) it else it.body(body) }

    private const val DECODING = "error(s) occurred while decoding request"

    val cases = listOf(
        json("the health check", Request(GET, "/health"), OK, "{}"),
        json("the bindings of each solution", post("""{"query": "x := data.admins[_]"}"""), OK, """{"result": [{"x": "alice"}, {"x": "bob"}]}"""),
        json("a query with an input", post("""{"query": "x := input.a", "input": {"a": 1}}"""), OK, """{"result": [{"x": 1}]}"""),
        json("a set and a wildcard", post("""{"query": "_ = 1; x = {1, 2}"}"""), OK, """{"result": [{"x": [1, 2]}]}"""),
        json("a solution with no bindings", post("""{"query": "true"}"""), OK, """{"result": [{}]}"""),
        json("no solution", post("""{"query": "x := data.nope"}"""), OK, "{}"),
        error("a parse error", post("""{"query": "x := "}"""), BAD_REQUEST, "invalid_parameter", "error(s) occurred while parsing query", setOf("rego_parse_error")),
        error("a compile error", post("""{"query": "x := y"}"""), BAD_REQUEST, "invalid_parameter", "error(s) occurred while compiling query", setOf("rego_unsafe_var_error")),
        error(
            "a conflict", post("""{"query": "data.authz.conflict", "input": {"x": true}}"""),
            INTERNAL_SERVER_ERROR, "internal_error", "error(s) occurred while evaluating query", setOf("eval_conflict_error"),
        ),
        error(
            "a query that is not a string", post("""{"query": 5}"""), BAD_REQUEST, "invalid_parameter",
            "$DECODING: json: cannot unmarshal number into Go struct field QueryRequestV1.query of type string",
        ),
        error("no query", post("{}"), INTERNAL_SERVER_ERROR, "internal_error", "cannot evaluate empty query"),
        error("a body that is not an object", post("[1]"), BAD_REQUEST, "invalid_parameter", "$DECODING: json: cannot unmarshal array into Go value of type types.QueryRequestV1"),
        error("no body", post(), BAD_REQUEST, "invalid_parameter", "$DECODING: EOF"),
        json("unknown parameters", post("""{"query": "x := data.admins[_]"}""", "?unknown=x&provided=false"), OK, """{"result": [{"x": "alice"}, {"x": "bob"}]}"""),
    )
}

package rego4k.server.contracts.apis

import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.INTERNAL_SERVER_ERROR
import org.http4k.core.Status.Companion.OK
import rego4k.encodings.JsonWriter
import rego4k.server.contracts.ContractCase.Companion.error
import rego4k.server.contracts.ContractCase.Companion.events
import rego4k.server.contracts.ContractCase.Companion.explanation
import rego4k.server.contracts.ContractCase.Companion.json
import rego4k.server.contracts.ContractCase.Companion.members
import rego4k.values.*

/** OPA's contract for the Query API and the health check, on the bundle of the tests. */
object QueryApiContract {
    private fun post(body: String? = null, parameters: String = "") =
        Request(POST, "/v1/query$parameters").let { if (body == null) it else it.body(body) }

    private const val SEND = "http.send({\"method\": \"get\", \"url\": \"http://127.0.0.1:1\"})"

    /** OPA refuses the [query], with an error of Rego with the [code]. */
    private fun unsafe(name: String, query: String, code: String) = error(
        name, post("${JsonWriter.write(Obj.of("query" to Str(query)))}"), BAD_REQUEST, "invalid_parameter", "error(s) occurred while compiling query", setOf(code),
    )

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
        json("the health check of the bundles and the plugins", Request(GET, "/health?bundles&plugins&exclude-plugin=decision_logs"), OK, "{}"),

        // A query of a client cannot send requests from the server (GHSA-f524-rf33-2jjr). The request would go to a port that is not open.
        unsafe("a call of http.send", "x := $SEND", "rego_type_error"),
        unsafe("a call of http.send in a comprehension", "x := [y | y := $SEND]", "rego_type_error"),
        unsafe("a call of http.send by its string name", "x := http[\"send\"]({})", "rego_type_error"),
        unsafe("http.send in the place of a builtin", "x := is_object({}) with is_object as http.send", "rego_compile_error"),
        unsafe("http.send in the place of a rule", "x := data.authz.allow with data.authz.allow as $SEND", "rego_type_error"),
        unsafe("a replacement of http.send", "data.authz.allow with http.send as {}", "rego_compile_error"),
        error(
            "GET with a call of http.send", Request(GET, "/v1/query?q=http.send(%7B%7D)"), BAD_REQUEST, "invalid_parameter",
            "error(s) occurred while compiling query", setOf("rego_type_error"),
        ),

        // The GET form: the query is the parameter q. OPA reads no input.
        json("GET of a query", Request(GET, "/v1/query?q=x%20%3A%3D%20data.admins%5B_%5D"), OK, """{"result": [{"x": "alice"}, {"x": "bob"}]}"""),
        json("GET ignores the input", Request(GET, "/v1/query?q=x%20%3A%3D%20input.a&input=%7B%22a%22%3A1%7D"), OK, "{}"),

        // The explanation of the evaluation. The Query API gives each form of it, also with no solution.
        explanation("explain=notes with pretty", post("""{"query": "x := data.admins[_]; trace(x)"}""", "?explain=notes&pretty"), OK, listOf(
            "query:1     Enter x = data.admins[_]; trace(x, _); _",
            "query:1     | Note \"alice\"",
            "query:1     Redo x = data.admins[_]; trace(x, _); _",
            "query:1     | Note \"bob\"",
        )),
        events("explain=fails with no solution", post("""{"query": "x := data.nope"}""", "?explain=fails"), OK, """[["enter", 0, 0, "body", ""], ["fail", 0, 0, "expr", ""]]"""),
        error("GET with no query", Request(GET, "/v1/query"), BAD_REQUEST, "invalid_parameter", "missing parameter 'q'"),
        error("GET with an empty query", Request(GET, "/v1/query?q="), INTERNAL_SERVER_ERROR, "internal_error", "cannot evaluate empty query"),
        error(
            "GET with a compile error", Request(GET, "/v1/query?q=x%20%3A%3D%20y"), BAD_REQUEST, "invalid_parameter",
            "error(s) occurred while compiling query", setOf("rego_unsafe_var_error"),
        ),
        members("metrics", post("""{"query": "true"}""", "?metrics"), OK) { body ->
            check((body["metrics"] as Obj)["timer_rego_query_eval_ns"] is Num) { "the metrics are ${body["metrics"]}" }
        },
        json("the Query API ignores provenance", post("""{"query": "true"}""", "?provenance"), OK, """{"result": [{}]}"""),
        json("unknown parameters", post("""{"query": "x := data.admins[_]"}""", "?unknown=x&provided=false"), OK, """{"result": [{"x": "alice"}, {"x": "bob"}]}"""),
    )
}

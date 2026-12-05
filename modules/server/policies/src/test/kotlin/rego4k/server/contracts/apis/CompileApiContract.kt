package rego4k.server.contracts.apis

import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.INTERNAL_SERVER_ERROR
import org.http4k.core.Status.Companion.OK
import rego4k.server.contracts.ContractCase.Companion.error
import rego4k.server.contracts.ContractCase.Companion.json
import rego4k.server.contracts.ContractCase.Companion.members
import rego4k.values.*

/** OPA's contract for the Compile API (`POST /v1/compile`), on the bundle of the tests. */
object CompileApiContract {
    private fun post(body: String? = null, parameters: String = "") =
        Request(POST, "/v1/compile$parameters").let { if (body == null) it else it.body(body) }

    private const val DECODING = "error(s) occurred while decoding request"

    /** OPA's AST JSON of the residual query `"<user>" = input.user`, as the body of one query. */
    private fun userIs(user: String) =
        """[{"index": 0, "terms": [{"type": "ref", "value": [{"type": "var", "value": "eq"}]}, {"type": "string", "value": "$user"}, """ +
            """{"type": "ref", "value": [{"type": "var", "value": "input"}, {"type": "string", "value": "user"}]}]}]"""

    /** OPA's AST JSON of the residual query `data.partial.authz.allow`, and of its support module with the default. */
    private val ALLOW_SUPPORT = """{"result": {"queries": [[{"index": 0, "terms": {"type": "ref", "value": [{"type": "var", "value": "data"},
        {"type": "string", "value": "partial"}, {"type": "string", "value": "authz"}, {"type": "string", "value": "allow"}]}}]],
      "support": [{"package": {"path": [{"type": "var", "value": "data"}, {"type": "string", "value": "partial"}, {"type": "string", "value": "authz"}]},
        "rules": [
          {"default": true, "head": {"name": "allow", "ref": [{"type": "var", "value": "allow"}], "value": {"type": "boolean", "value": false}},
           "body": [{"index": 0, "generated": true, "terms": {"type": "boolean", "value": true}}]},
          {"head": {"name": "allow", "ref": [{"type": "var", "value": "allow"}], "value": {"type": "boolean", "value": true}},
           "body": [{"index": 0, "terms": [{"type": "ref", "value": [{"type": "var", "value": "internal"}, {"type": "string", "value": "member_2"}]},
             {"type": "ref", "value": [{"type": "var", "value": "input"}, {"type": "string", "value": "user"}]},
             {"type": "array", "value": [{"type": "string", "value": "alice"}, {"type": "string", "value": "bob"}]}]}]}]}]}}"""

    val cases = listOf(
        json("a residual query for each solution", post("""{"query": "data.authz.users[input.user]"}"""), OK,
            """{"result": {"queries": [${userIs("alice")}, ${userIs("bob")}]}}"""),
        json("a support module for a rule with a default", post("""{"query": "data.authz.allow"}"""), OK, ALLOW_SUPPORT),
        json("a query that is always true", post("""{"query": "1 == 1"}"""), OK, """{"result": {"queries": [[]]}}"""),
        json("a query that is never true", post("""{"query": "1 == 2"}"""), OK, """{"result": {}}"""),
        json("a known input", post("""{"query": "data.authz.allow == true", "input": {"user": "carol"}, "unknowns": ["input.role"]}"""), OK, """{"result": {}}"""),
        json("no unknowns", post("""{"query": "data.authz.allow == true", "input": {"user": "alice"}, "unknowns": []}"""), OK, """{"result": {"queries": [[]]}}"""),
        json("null members", post("""{"query": "data.authz.users[input.user]", "input": null, "unknowns": null, "options": null}"""), OK,
            """{"result": {"queries": [${userIs("alice")}, ${userIs("bob")}]}}"""),
        json(
            "a rule that the evaluator does not inline", post("""{"query": "data.authz.allow", "options": {"disableInlining": ["data.authz.allow"]}}"""),
            OK, ALLOW_SUPPORT,
        ),
        json(
            "a nondeterministic builtin with known operands", post("""{"query": "time.now_ns() > 0", "unknowns": [], "options": {"nondeterministicBuiltins": true}}"""),
            OK, """{"result": {"queries": [[]]}}""",
        ),
        members("a nondeterministic builtin is saved", post("""{"query": "time.now_ns() > 0", "unknowns": []}"""), OK) { body ->
            val query = (((body["result"] as Obj)["queries"] as Arr).items.single() as Arr).items.single() as Obj
            check(((query["terms"] as Arr).items[1] as Obj)["type"] == Str("call")) { "the query is $query" }
        },
        error(
            "http.send (GHSA-f524-rf33-2jjr)", post("""{"query": "http.send({})"}"""), BAD_REQUEST, "invalid_parameter",
            "error(s) occurred while compiling module(s)", setOf("rego_type_error"),
        ),
        error(
            "http.send in the place of a builtin (GHSA-f524-rf33-2jjr)", post("""{"query": "is_object({}) with is_object as http.send"}"""), BAD_REQUEST,
            "invalid_parameter", "error(s) occurred while compiling module(s)", setOf("rego_compile_error"),
        ),
        members("metrics", post("""{"query": "1 == 1"}""", "?metrics"), OK) { body ->
            check((body["metrics"] as Obj)["timer_rego_partial_eval_ns"] is Num) { "the metrics are ${body["metrics"]}" }
        },
        error("a parse error", post("""{"query": "x := "}"""), BAD_REQUEST, "invalid_parameter", "error(s) occurred while parsing query", setOf("rego_parse_error")),
        error("a compile error", post("""{"query": "x := y"}"""), BAD_REQUEST, "invalid_parameter", "error(s) occurred while compiling module(s)", setOf("rego_unsafe_var_error")),
        error("no query", post("{}"), BAD_REQUEST, "invalid_parameter", "missing required 'query' value"),
        error("an empty query", post("""{"query": "  "}"""), BAD_REQUEST, "invalid_parameter", "missing required 'query' value"),
        error("no body", post(), BAD_REQUEST, "invalid_parameter", "$DECODING: EOF"),
        error("a body that is not an object", post("[1]"), BAD_REQUEST, "invalid_parameter", "$DECODING: json: cannot unmarshal array into Go value of type types.CompileRequestV1"),
        error(
            "a query that is not a string", post("""{"query": 5}"""), BAD_REQUEST, "invalid_parameter",
            "$DECODING: json: cannot unmarshal number into Go struct field CompileRequestV1.query of type string",
        ),
        error(
            "unknowns that are not an array", post("""{"query": "1 == 1", "unknowns": "input"}"""), BAD_REQUEST, "invalid_parameter",
            "$DECODING: json: cannot unmarshal string into Go struct field CompileRequestV1.unknowns of type []string",
        ),
        error(
            "an unknown that is not a string", post("""{"query": "1 == 1", "unknowns": [1]}"""), BAD_REQUEST, "invalid_parameter",
            "$DECODING: json: cannot unmarshal number into CompileRequestV1.unknowns.0 of type string",
        ),
        error(
            "options that are not an object", post("""{"query": "1 == 1", "options": 5}"""), BAD_REQUEST, "invalid_parameter",
            "$DECODING: json: cannot unmarshal number into Go struct field CompileRequestV1.options of type struct { " +
                "DisableInlining []string \"json:\\\"disableInlining,omitempty\\\"\"; NondeterministicBuiltins bool \"json:\\\"nondeterministicBuiltins\\\"\" }",
        ),
        error(
            "a disableInlining that is not an array", post("""{"query": "1 == 1", "options": {"disableInlining": "x"}}"""), BAD_REQUEST, "invalid_parameter",
            "$DECODING: json: cannot unmarshal string into Go struct field CompileRequestV1.options.disableInlining of type []string",
        ),
        error(
            "a nondeterministicBuiltins that is not a boolean", post("""{"query": "1 == 1", "options": {"nondeterministicBuiltins": "x"}}"""), BAD_REQUEST,
            "invalid_parameter", "$DECODING: json: cannot unmarshal string into Go struct field CompileRequestV1.options.nondeterministicBuiltins of type bool",
        ),
        error(
            "a disableInlining that is not a ref", post("""{"query": "1 == 1", "options": {"disableInlining": ["1"]}}"""), INTERNAL_SERVER_ERROR,
            "internal_error", "expected ref but got 1",
        ),
    )
}

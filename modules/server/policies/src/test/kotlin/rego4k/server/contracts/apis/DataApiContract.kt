package rego4k.server.contracts.apis

import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.INTERNAL_SERVER_ERROR
import org.http4k.core.Status.Companion.OK
import rego4k.server.contracts.ContractCase.Companion.error
import rego4k.server.contracts.ContractCase.Companion.events
import rego4k.server.contracts.ContractCase.Companion.explanation
import rego4k.server.contracts.ContractCase.Companion.json
import rego4k.server.contracts.ContractCase.Companion.members
import rego4k.server.contracts.ContractCase.Companion.text
import rego4k.values.*

/**
 * OPA's contract for the Data API, on the bundle of the tests (`bundle/` next to `TestServers`). OPA ignores a query
 * parameter that it does not know, and reads a boolean parameter such as `provided` as `true` only for `true` in any
 * case or no value. Thus `provided=false` gives OPA's response.
 */
object DataApiContract {
    private const val MISSING_INPUT = """"warning": {"code": "api_usage_warning", "message": "'input' key missing from the request"}"""
    private const val ALL = """{"allow": true, "epoch_date": [1970, 1, 1], "loopback": ["127.0.0.1"], "users": ["alice", "bob"]}"""

    private fun post(path: String, body: String? = null) = Request(POST, path).let { if (body == null) it else it.body(body) }

    private fun get(path: String) = Request(GET, path)

    /** The input `{"user": "alice"}`, as the value of a query parameter. */
    private const val ALICE = "%7B%22user%22%3A%22alice%22%7D"

    private fun malformed(body: String, message: String) =
        error("a body $body", post("/v1/data/authz/allow", body), BAD_REQUEST, "invalid_parameter", "body contains malformed input document: $message")

    val cases = listOf(
        json("a document with an input", post("/v1/data/authz/allow", """{"input": {"user": "alice"}}"""), OK, """{"result": true}"""),
        json("a default value", post("/v1/data/authz/allow", """{"input": {"user": "carol"}}"""), OK, """{"result": false}"""),
        json("no body", post("/v1/data/authz/allow"), OK, """{"result": false, $MISSING_INPUT}"""),
        json("a blank body", post("/v1/data/authz/allow", "  "), OK, """{"result": false, $MISSING_INPUT}"""),
        json("the body null", post("/v1/data/authz/allow", "null"), OK, """{"result": false, $MISSING_INPUT}"""),
        json("the input null", post("/v1/data/authz/allow", """{"input": null}"""), OK, """{"result": false, $MISSING_INPUT}"""),
        json("an empty object", post("/v1/data/authz/allow", "{}"), OK, """{"result": false, $MISSING_INPUT}"""),
        json("text after the JSON value", post("/v1/data/authz/allow", """{"input": {"user": "alice"}} trailing text"""), OK, """{"result": true}"""),
        json("an undefined document", post("/v1/data/authz/missing", """{"input": {}}"""), OK, "{}"),
        json("a set", post("/v1/data/authz/users", """{"input": {}}"""), OK, """{"result": ["alice", "bob"]}"""),
        json("a package", post("/v1/data/authz", """{"input": {"user": "bob"}}"""), OK, """{"result": $ALL}"""),
        json("all the data", post("/v1/data", """{"input": {"user": "bob"}}"""), OK, """{"result": {"admins": ["alice", "bob"], "authz": $ALL}}"""),
        json("a builtin error is undefined", post("/v1/data/authz/fail", """{"input": {"divide": true}}"""), OK, "{}"),
        error(
            "a conflict", post("/v1/data/authz/conflict", """{"input": {"x": true}}"""),
            INTERNAL_SERVER_ERROR, "internal_error", "error(s) occurred while evaluating query", setOf("eval_conflict_error"),
        ),
        malformed("{bad", "invalid character 'b' looking for beginning of object key string"),
        malformed("""{"input":""", "unexpected EOF"),
        malformed("[1]", "json: cannot unmarshal array into Go value of type types.alias"),
        malformed("\"s\"", "json: cannot unmarshal string into Go value of type types.alias"),
        malformed("1", "json: cannot unmarshal number into Go value of type types.alias"),
        malformed("true", "json: cannot unmarshal bool into Go value of type types.alias"),
        json("an unknown parameter", post("/v1/data/authz/allow?unknown=x", """{"input": {"user": "alice"}}"""), OK, """{"result": true}"""),
        json("provided=false", post("/v1/data/authz/allow?provided=false", """{"input": {"user": "alice"}}"""), OK, """{"result": true}"""),
        json("provided=yes", post("/v1/data/authz/allow?provided=yes", """{"input": {"user": "alice"}}"""), OK, """{"result": true}"""),

        // A part of a path that is an integer is a number. No part can add Rego to the query (GHSA-6m8w-jc87-6cr7).
        json("an index of an array", get("/v1/data/admins/1"), OK, """{"result": "bob"}"""),
        json("an index with zeros", get("/v1/data/admins/01"), OK, """{"result": "bob"}"""),
        json("an index of the array of a rule", get("/v1/data/authz/epoch_date/0"), OK, """{"result": 1970}"""),
        json("a negative index", get("/v1/data/admins/-1"), OK, "{}"),
        json("a part with Rego", get("/v1/data/authz/allow%5D;true;data%5B0"), OK, "{}"),
        json("a part with a backslash", get("/v1/data/authz/allow%5C"), OK, "{}"),
        json("a part with a line feed", get("/v1/data/authz/allow%0A"), OK, "{}"),

        // The GET form: the input is the parameter input, and no input gives no warning.
        json("GET with an input", get("/v1/data/authz/allow?input=$ALICE"), OK, """{"result": true}"""),
        json("GET with no input", get("/v1/data/authz/allow"), OK, """{"result": false}"""),
        json("GET with two inputs: the last one counts", get("/v1/data/authz/allow?input=$ALICE&input=%7B%7D"), OK, """{"result": false}"""),
        json("GET of all the data", get("/v1/data"), OK, """{"result": {"admins": ["alice", "bob"], "authz": ${ALL.replace("\"allow\": true", "\"allow\": false")}}}"""),
        error(
            "GET with an input that is not JSON", get("/v1/data/authz/allow?input=bad"), BAD_REQUEST, "invalid_parameter",
            "parameter contains malformed input document: invalid character 'b' looking for beginning of value",
        ),

        // The parameters of OPA
        text("pretty", get("/v1/data/authz/allow?pretty=true&input=$ALICE"), OK, "{\n  \"result\": true\n}\n"),
        members("metrics", post("/v1/data/authz/allow?metrics", """{"input": {"user": "alice"}}"""), OK) { body ->
            check(body["result"] == Bool.TRUE)
            check((body["metrics"] as Obj)["timer_rego_query_eval_ns"] is Num) { "the metrics are ${body["metrics"]}" }
        },
        members("instrument", post("/v1/data/authz/allow?instrument=true", """{"input": {"user": "alice"}}"""), OK) { body ->
            check((body["metrics"] as Obj)["timer_rego_query_eval_ns"] is Num) { "the metrics are ${body["metrics"]}" }
        },
        members("provenance", post("/v1/data/authz/allow?provenance", """{"input": {"user": "alice"}}"""), OK) { body ->
            val provenance = body["provenance"] as Obj
            check(provenance.keys == setOf("version", "build_commit", "build_timestamp", "build_hostname", "bundles").map(::Str).toSet()) { "$provenance" }
            check(provenance["bundles"] == Obj.of("default" to Obj.of("revision" to Str("")))) { "$provenance" }
        },
        error(
            "strict-builtin-errors", post("/v1/data/authz/fail?strict-builtin-errors", """{"input": {"divide": true}}"""),
            INTERNAL_SERVER_ERROR, "internal_error", "error(s) occurred while evaluating query", setOf("eval_builtin_error"),
        ),
        json("strict-builtin-errors=false", post("/v1/data/authz/fail?strict-builtin-errors=false", """{"input": {"divide": true}}"""), OK, "{}"),

        // The explanation of the evaluation: the trace in one of OPA's forms. A body has no locations of its own.
        explanation("explain=full with pretty", post("/v1/data/authz/allow?explain=full&pretty", """{"input": {"user": "alice"}}"""), OK, listOf(
            "query:1                 Enter data.authz.allow = _",
            "query:1                 | Eval data.authz.allow = _",
            "query:1                 | Index data.authz.allow (matched 1 rule, early exit)",
            "authz/policy.rego:5     | Enter data.authz.allow",
            "authz/policy.rego:5     | | Eval __local6__ = input.user",
            "authz/policy.rego:5     | | Eval __local7__ = data.admins",
            "authz/policy.rego:5     | | Eval internal.member_2(__local6__, __local7__)",
            "authz/policy.rego:5     | | Exit data.authz.allow early",
            "query:1                 | Exit data.authz.allow = _",
            "query:1                 Redo data.authz.allow = _",
            "query:1                 | Redo data.authz.allow = _",
            "authz/policy.rego:5     | Redo data.authz.allow",
            "authz/policy.rego:5     | | Redo internal.member_2(__local6__, __local7__)",
            "authz/policy.rego:5     | | Redo __local7__ = data.admins",
            "authz/policy.rego:5     | | Redo __local6__ = input.user",
        )),
        events(
            "explain=full", post("/v1/data/authz/allow?explain=full", """{"input": {"user": "alice"}}"""), OK,
            """[["enter", 0, 0, "body", ""], ["eval", 0, 0, "expr", ""], ["index", 0, 0, "expr", "(matched 1 rule, early exit)"],
                ["enter", 1, 0, "rule", ""], ["eval", 1, 0, "expr", ""], ["eval", 1, 0, "expr", ""], ["eval", 1, 0, "expr", ""],
                ["exit", 1, 0, "rule", "early"], ["exit", 0, 0, "body", ""], ["redo", 0, 0, "body", ""], ["redo", 0, 0, "expr", ""],
                ["redo", 1, 0, "rule", ""], ["redo", 1, 0, "expr", ""], ["redo", 1, 0, "expr", ""], ["redo", 1, 0, "expr", ""]]""",
        ),
        json("explain=notes with no notes", post("/v1/data/authz/allow?explain=notes", """{"input": {"user": "alice"}}"""), OK, """{"explanation": [], "result": true}"""),
        json("explain=notes with pretty and no notes", post("/v1/data/authz/allow?explain=notes&pretty", """{"input": {"user": "alice"}}"""), OK, """{"explanation": [""], "result": true}"""),
        explanation("explain=fails", post("/v1/data/authz/allow?explain=fails&pretty", """{"input": {"user": "carol"}}"""), OK, listOf(
            "query:1                 Enter data.authz.allow = _",
            "authz/policy.rego:5     | Enter data.authz.allow",
            "authz/policy.rego:5     | | Fail internal.member_2(__local6__, __local7__)",
        )),
        members("explain=debug has the unifications", post("/v1/data/authz/allow?explain=debug", """{"input": {"user": "alice"}}"""), OK) { body ->
            check((body["explanation"] as Arr).items.any { (it as Obj)["op"] == Str("unify") }) { "no unify in ${body["explanation"]}" }
        },
        json("an unknown explanation", post("/v1/data/authz/allow?explain=all", """{"input": {"user": "alice"}}"""), OK, """{"result": true}"""),
        json("the first explanation that OPA knows counts", post("/v1/data/authz/allow?explain=all&explain=notes", """{"input": {"user": "alice"}}"""), OK, """{"explanation": [], "result": true}"""),
        explanation("an undefined document has the full explanation", post("/v1/data/authz/missing?explain=full&pretty", """{"input": {}}"""), OK, listOf(
            "query:1     Enter data.authz.missing = _",
            "query:1     | Eval data.authz.missing = _",
            "query:1     | Fail data.authz.missing = _",
        )),
        json("an undefined document has no other explanation", post("/v1/data/authz/missing?explain=fails", """{"input": {}}"""), OK, "{}"),
    )
}

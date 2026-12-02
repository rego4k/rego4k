package rego4k.server.contracts

import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.INTERNAL_SERVER_ERROR
import org.http4k.core.Status.Companion.OK
import rego4k.server.contracts.ContractCase.Companion.error
import rego4k.server.contracts.ContractCase.Companion.json

/**
 * OPA's contract for the Data API, on the bundle of the tests (`bundle/` next to `TestServers`). OPA ignores a query
 * parameter that it does not know, and reads a boolean parameter such as `provided` as `true` only for `true` in any
 * case or no value. Thus `provided=false` gives OPA's response.
 */
object DataApiContract {
    private const val MISSING_INPUT = """"warning": {"code": "api_usage_warning", "message": "'input' key missing from the request"}"""
    private const val ALL = """{"allow": true, "epoch_date": [1970, 1, 1], "loopback": ["127.0.0.1"], "users": ["alice", "bob"]}"""

    private fun post(path: String, body: String? = null) = Request(POST, path).let { if (body == null) it else it.body(body) }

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
    )
}

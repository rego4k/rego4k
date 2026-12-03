package rego4k.capabilities.contracts

import org.junit.jupiter.api.TestFactory
import rego4k.capabilities.Case
import rego4k.capabilities.Engines
import rego4k.capabilities.Outcome.Errors
import rego4k.capabilities.Outcome.Result
import rego4k.capabilities.TestBundles.bundle
import rego4k.capabilities.contract
import rego4k.encodings.JsonReader
import rego4k.opa.capabilities.PartialEvaluation
import rego4k.opa.capabilities.PartialResponse
import rego4k.values.Obj
import rego4k.values.Str

/** The contract of [PartialEvaluation]: `opa eval --partial` and the Compile API. */
class PartialEvaluationTest {
    private val policy = bundle(
        "authz/policy.rego" to """
            package authz

            default allow := false

            allow if input.user == "alice"

            allow if is_admin

            is_admin if input.role == "admin"
        """.trimIndent() + "\n",
    )

    /** OPA's AST JSON of the body `input.<key> = "<value>"`. */
    private fun equals(key: String, value: String) = JsonReader.parse(
        """[{"index": 0, "terms": [{"type": "ref", "value": [{"type": "var", "value": "eq"}]},
            {"type": "ref", "value": [{"type": "var", "value": "input"}, {"type": "string", "value": "$key"}]}, {"type": "string", "value": "$value"}]}]""",
    )

    /** The queries and the support modules of a response. */
    private fun PartialResponse.parts() = queries to support

    private val cases = listOf(
        Case<PartialEvaluation>("a condition on the input", Result(listOf(equals("user", "alice"), equals("role", "admin")) to emptyList<Any>())) {
            it.partial(policy, "data.authz.allow == true").parts()
        },
        Case("a known input", Result(listOf(equals("role", "admin")) to emptyList<Any>())) {
            it.partial(policy, "data.authz.allow == true", Obj.of("user" to Str("bob")), listOf("input.role")).parts()
        },
        Case("a query that is never true", Result(emptyList<Any>() to emptyList<Any>())) { it.partial(policy, "1 == 2").parts() },
        Case("an unsafe var", Errors("1:1: rego_unsafe_var_error: var y is unsafe")) { it.partial(policy, "x := y") },
    )

    @TestFactory
    fun `each engine evaluates partially as OPA does`() = contract(Engines.partialEvaluation, cases)
}

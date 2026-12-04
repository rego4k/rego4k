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
import rego4k.partial.PartialOptions
import rego4k.values.Arr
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

            default level := "none"

            level := "owner" if input.owner == "alice"
        """.trimIndent() + "\n",
    )

    /** OPA's AST JSON of the query and of the support module of the rule `level`, which has a default. */
    private val withSupport = JsonReader.parse(
        """{"queries": [[{"index": 0, "terms": [{"type": "ref", "value": [{"type": "var", "value": "eq"}]},
            {"type": "ref", "value": [{"type": "var", "value": "data"}, {"type": "string", "value": "partial"}, {"type": "string", "value": "authz"}, {"type": "string", "value": "level"}]},
            {"type": "var", "value": "x"}]}]],
          "support": [{"package": {"path": [{"type": "var", "value": "data"}, {"type": "string", "value": "partial"}, {"type": "string", "value": "authz"}]},
            "rules": [
              {"default": true, "head": {"name": "level", "ref": [{"type": "var", "value": "level"}], "value": {"type": "string", "value": "none"}},
               "body": [{"index": 0, "generated": true, "terms": {"type": "boolean", "value": true}}]},
              {"head": {"name": "level", "ref": [{"type": "var", "value": "level"}], "value": {"type": "string", "value": "owner"}},
               "body": [{"index": 0, "terms": [{"type": "ref", "value": [{"type": "var", "value": "eq"}]},
                 {"type": "ref", "value": [{"type": "var", "value": "input"}, {"type": "string", "value": "owner"}]}, {"type": "string", "value": "alice"}]}]}]}]}""",
    ) as Obj

    /** OPA's AST JSON of the body `input.<key> = "<value>"`. */
    private fun equals(key: String, value: String) = JsonReader.parse(
        """[{"index": 0, "terms": [{"type": "ref", "value": [{"type": "var", "value": "eq"}]},
            {"type": "ref", "value": [{"type": "var", "value": "input"}, {"type": "string", "value": "$key"}]}, {"type": "string", "value": "$value"}]}]""",
    )

    /** OPA's AST JSON of the query `data.partial.authz.is_admin` and of the support module of the rule `is_admin`. */
    private val isAdminSupport = JsonReader.parse(
        """{"queries": [[{"index": 0, "terms": {"type": "ref", "value": [{"type": "var", "value": "data"}, {"type": "string", "value": "partial"},
            {"type": "string", "value": "authz"}, {"type": "string", "value": "is_admin"}]}}]],
          "support": [{"package": {"path": [{"type": "var", "value": "data"}, {"type": "string", "value": "partial"}, {"type": "string", "value": "authz"}]},
            "rules": [
              {"head": {"name": "is_admin", "ref": [{"type": "var", "value": "is_admin"}], "value": {"type": "boolean", "value": true}},
               "body": [{"index": 0, "terms": [{"type": "ref", "value": [{"type": "var", "value": "eq"}]},
                 {"type": "ref", "value": [{"type": "var", "value": "input"}, {"type": "string", "value": "role"}]}, {"type": "string", "value": "admin"}]}]}]}]}""",
    ) as Obj

    /**
     * OPA's AST JSON of the query `data.partial.authz.is_admin = $_term_0_0; $_term_0_0`, which shallow inlining gives:
     * the evaluator saves the value of the support rule in a var.
     */
    private val shallowQuery = JsonReader.parse(
        """[{"index": 0, "terms": [{"type": "ref", "value": [{"type": "var", "value": "eq"}]},
            {"type": "ref", "value": [{"type": "var", "value": "data"}, {"type": "string", "value": "partial"}, {"type": "string", "value": "authz"}, {"type": "string", "value": "is_admin"}]},
            {"type": "var", "value": "${'$'}_term_0_0"}]},
          {"index": 1, "terms": {"type": "var", "value": "${'$'}_term_0_0"}}]""",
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
        Case("a support module for a rule with a default", Result((withSupport["queries"] as Arr).items to (withSupport["support"] as Arr).items)) {
            it.partial(policy, "x = data.authz.level").parts()
        },
        Case("a query that is never true", Result(emptyList<Any>() to emptyList<Any>())) { it.partial(policy, "1 == 2").parts() },
        Case("an unsafe var", Errors("1:1: rego_unsafe_var_error: var y is unsafe")) { it.partial(policy, "x := y") },
        Case("a rule that the evaluator does not inline", Result((isAdminSupport["queries"] as Arr).items to (isAdminSupport["support"] as Arr).items)) {
            it.partial(policy, "data.authz.is_admin", options = PartialOptions(disableInlining = listOf("data.authz.is_admin"))).parts()
        },
        Case(
            "shallow inlining", Result(listOf(shallowQuery) to (isAdminSupport["support"] as Arr).items),
            mapOf(Engines.OPA_SERVER to NO_SHALLOW_INLINING, Engines.REGO4K_SERVER to NO_SHALLOW_INLINING),
        ) {
            it.partial(policy, "data.authz.is_admin", options = PartialOptions(shallowInlining = true)).parts()
        },
        Case(
            "a nondeterministic builtin with known operands", Result(listOf(Arr.EMPTY) to emptyList<Any>()),
            mapOf(Engines.EMBEDDED to ONLY_PURE, Engines.REGO4K_SERVER to ONLY_PURE),
        ) {
            it.partial(policy, "time.now_ns() > 0", unknowns = emptyList(), options = PartialOptions(nondeterministicBuiltins = true)).parts()
        },
    )

    @TestFactory
    fun `each engine evaluates partially as OPA does`() = contract(Engines.partialEvaluation, cases)

    private companion object {
        const val NO_SHALLOW_INLINING = "OPA's Compile API has no option for shallow inlining"

        const val ONLY_PURE = "the engine of the tests has only the pure builtins, and time.now_ns needs Builtins.Provided.stdlib"
    }
}

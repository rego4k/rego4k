package rego4k.capabilities.contracts

import org.junit.jupiter.api.TestFactory
import rego4k.capabilities.Case
import rego4k.capabilities.Engines
import rego4k.capabilities.Engines.EMBEDDED
import rego4k.capabilities.Engines.OPA_SERVER
import rego4k.capabilities.Engines.REGO4K_SERVER
import rego4k.capabilities.Outcome.Errors
import rego4k.capabilities.Outcome.Result
import rego4k.capabilities.TestBundles.authz
import rego4k.capabilities.TestBundles.unsafe
import rego4k.capabilities.contract
import rego4k.evaluator.tracers.explanations.Explanation
import rego4k.opa.capabilities.EvalOptions
import rego4k.opa.capabilities.Evaluation
import rego4k.opa.capabilities.QueryResponse
import rego4k.values.Arr
import rego4k.values.Bool
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.Str

/** The contract of [Evaluation]: `opa eval`, the Query API and the Data API. */
class EvaluationTest {
    private val alice = Obj.of("user" to Str("alice"))
    private val names = Arr(listOf(Str("alice"), Str("bob")))

    private val cases = listOf(
        Case<Evaluation>("the document at a path", Result(Bool.TRUE)) { it.data(authz, "authz/allow", alice).result },
        Case("an undefined document", Result(null)) { it.data(authz, "authz/allow", Obj.of("user" to Str("bob"))).result },
        Case("a document with no input", Result(names)) { it.data(authz, "users").result },
        Case("a package", Result(Obj.of("conflict" to Num(1), "names" to names, "traced" to Bool.TRUE))) { it.data(authz, "authz").result },
        Case("a conflict", differences = mapOf(EMBEDDED to CONFLICT, REGO4K_SERVER to CONFLICT), expected = Errors("authz/policy.rego:8: eval_conflict_error: rule data.authz.conflict produced conflicting values:\n  1 at authz/policy.rego:7\n  2 at authz/policy.rego:8")) {
            it.data(authz, "authz/conflict", Obj.of("conflict" to Bool.TRUE))
        },
        Case("the bindings of each solution", Result(listOf(mapOf("x" to Str("alice")), mapOf("x" to Str("bob"))))) {
            it.query(authz, "x := data.users[_]").result
        },
        Case("a query with an input", Result(listOf(mapOf("x" to Str("alice"))))) { it.query(authz, "x := input.user", alice).result },
        Case("a query with no solution", Result(emptyList<Any>())) { it.query(authz, "x := data.nothing").result },
        Case("a solution with no bindings", Result(listOf(emptyMap<String, Any>()))) { it.query(authz, "data.authz.allow", alice).result },
        Case("one expression with the value false", Result(listOf(emptyMap<String, Any>())), mapOf(EMBEDDED to CAPTURE, REGO4K_SERVER to CAPTURE)) { it.query(authz, "1 == 2").result },
        Case("two expressions, the first false", Result(emptyList<Any>())) { it.query(authz, "1 == 2; true").result },
        Case("an unsafe var in the query", Errors("1:1: rego_unsafe_var_error: var y is unsafe")) { it.query(authz, "x := y") },
        Case("an unsafe var in a module", Errors("bad/policy.rego:3: rego_unsafe_var_error: var y is unsafe")) { it.query(unsafe, "x := 1") },
        Case("a builtin error is undefined", Result(emptyList<Any>())) { it.query(authz, "x := 1 / 0").result },
        Case("a strict builtin error in a document", Errors("authz/policy.rego:12: eval_builtin_error: div: divide by zero")) {
            it.data(authz, "authz/division", options = EvalOptions(strictBuiltinErrors = true))
        },
        Case("a strict builtin error in a query", Errors("1:6: eval_builtin_error: div: divide by zero"), mapOf(OPA_SERVER to NO_STRICT_QUERY)) {
            it.query(authz, "x := 1 / 0", options = EvalOptions(strictBuiltinErrors = true))
        },
        Case("the notes of the explanation", Result(QueryResponse(listOf(mapOf("x" to Num(1))), listOf("query:1     Enter trace(\"hi\", _); x = 1; _", "query:1     | Note \"hi\"")))) {
            it.query(authz, "trace(\"hi\"); x := 1", options = EvalOptions(explain = Explanation.NOTES)).let { response -> QueryResponse(response.result, response.explanation) }
        },
        Case(
            "the notes of the explanation of a document",
            differences = mapOf(EMBEDDED to DATA_QUERY),
            expected = Result(listOf("query:1                  Enter data.authz.traced = _", "authz/policy.rego:10     | Enter data.authz.traced", "authz/policy.rego:10     | | Note \"hi\"")),
        ) {
            it.data(authz, "authz/traced", options = EvalOptions(explain = Explanation.NOTES)).explanation
        },
    )

    private companion object {
        const val CONFLICT = "the message of a conflict in rego4k has no values and no locations"
        const val CAPTURE = "rego4k does not capture the value of a query with one expression, as OPA's rego package does"
        const val NO_STRICT_QUERY = "OPA's Query API ignores the parameter strict-builtin-errors"
        const val DATA_QUERY = "the explanation of a document shows the query of rego4k: __result__ = data.authz.traced"
    }

    @TestFactory
    fun `each engine evaluates as OPA does`() = contract(Engines.evaluation, cases)
}

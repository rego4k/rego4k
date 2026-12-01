package rego4k.evaluator.rules

import rego4k.ast.terms.*
import rego4k.ast.Rule
import rego4k.values.*
import rego4k.evaluator.constantValue
import rego4k.evaluator.contexts.Env

/**
 * Returns true if the evaluator can stop at the first solution of the [branches] of complete rules or functions, as OPA
 * does (`IndexResult.EarlyExit`): each rule and each `else` branch has a constant value, and all these values are the same.
 * OPA decides it for the candidates of its rule index (see [candidates]).
 * Then the other solutions cannot give another value. Thus OPA does not evaluate them, and does not report their errors.
 *
 * ```rego
 * allow if input.admin
 * allow if input.owner          # true: both rules give true
 *
 * p := 1 if input.a
 * p := x if x := input.b        # false: x is not a constant
 * ```
 */
internal fun earlyExit(branches: List<List<Rule.Defined>>): Boolean {
    val env = Env()
    val values = branches.flatten().map { constantValue(it.head.value ?: Scalar(Bool.TRUE), env) }
    return values.all { it != null } && values.distinct().size <= 1
}

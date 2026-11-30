package rego4k.evaluator.rules

import rego4k.ast.terms.*
import rego4k.compiler.compiled.CompiledRule
import rego4k.values.*

/**
 * Returns true if the evaluator can stop at the first solution of the complete rules or the functions [rules], as OPA
 * does (`IndexResult.EarlyExit`): each rule and each `else` branch has a constant value, and all these values are the same.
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
internal fun earlyExit(rules: List<CompiledRule>): Boolean {
    val values = rules.flatMap { r -> r.elseChain.map { constantValue(it.head.value ?: Scalar(Bool.TRUE)) } }
    return values.all { it != null } && values.distinct().size <= 1
}

/** The value of [t] if it is a constant: a scalar, or a collection of constants. If not, null. */
private fun constantValue(t: Term): Value? = when (t) {
    is Scalar -> t.value
    is ArrayTerm -> Arr(t.items.map { constantValue(it) ?: return null })
    is SetTerm -> SetV(t.items.map { constantValue(it) ?: return null })
    is ObjectTerm -> Obj(t.entries.map { (constantValue(it.first) ?: return null) to (constantValue(it.second) ?: return null) })
    else -> null
}

package rego4k.evaluator.analysis

import rego4k.ast.terms.*
import rego4k.evaluator.contexts.Env
import rego4k.optins.Rego4kVolatile
import rego4k.trampolines.STACK_LEVELS
import rego4k.values.*

// The values of terms that need no evaluation: constants, bound vars and collections of these.

/**
 * The value of [t] if it is a collection of constants, at any depth. If not, null. Its value is the value that
 * [rego4k.evaluator.evalTerm] gives, but one walk finds it. Thus arrays nested 10000 levels deep take linear time, not
 * one walk of the items for each level.
 */
@Rego4kVolatile fun groundValue(t: Term): Value? = if (t !is ArrayTerm && t !is SetTerm && t !is ObjectTerm) null else constantValue(t, null, 0)

/** The value of [t] if it has one without an evaluation: a constant or a bound var. If not, null. */
@Rego4kVolatile fun knownValue(t: Term, env: Env): Value? = when (t) {
    is Scalar -> t.value
    is Var -> env[t.name]
    else -> null
}

/**
 * The value of [t] if it has one without an evaluation: a constant, a bound var, or a collection of these. If not, null.
 *
 * ```rego
 * [1, {"a": x}]     # [1, {"a": 2}] if x is 2
 * [1, input.a]      # null: a ref needs an evaluation
 * ```
 */
@Rego4kVolatile fun constantValue(t: Term, env: Env): Value? = constantValue(t, env, 0)

/**
 * [constantValue] of [t] at the [depth] of the recursion. Without an [env], a var has no value: then it is [groundValue].
 * See [STACK_LEVELS] for the form of the recursion.
 */
private fun constantValue(t: Term, env: Env?, depth: Int): Value? =
    constantLevel(t, env) { if (depth < STACK_LEVELS) constantValue(it, env, depth + 1) else deepConstantValue(it, env) }

private fun deepConstantValue(t: Term, env: Env?): Value? = DeepRecursiveFunction<Term, Value?> { part -> constantLevel(part, env) { callRecursive(it) } }(t)

/** One level of [constantValue]: the value of [t] from the [value]s of its parts. */
private inline fun constantLevel(t: Term, env: Env?, value: (Term) -> Value?): Value? = when (t) {
    is Scalar -> t.value
    is Var -> env?.get(t.name)
    is ArrayTerm -> Arr(t.items.map { value(it) ?: return null })
    is SetTerm -> SetV(t.items.map { value(it) ?: return null })
    is ObjectTerm -> Obj(t.entries.map { (value(it.first) ?: return null) to (value(it.second) ?: return null) })
    else -> null
}

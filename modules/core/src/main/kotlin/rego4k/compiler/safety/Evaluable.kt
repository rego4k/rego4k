package rego4k.compiler.safety

import rego4k.values.Str
import rego4k.ast.terms.*
import rego4k.ast.traversals.collectVars
import rego4k.ast.traversals.evaluable
import rego4k.ast.traversals.evaluableAll
import rego4k.optins.Rego4kVolatile

// Whether a term can be evaluated with the vars that are bound. The rule is in `ast/traversals/Evaluable.kt`,
// because the evaluator uses the same rule.

/**
 * Returns true if [t] can be evaluated to a value when the vars for which [isBound] is true are bound. The vars in ref
 * paths can be unbound. A comprehension can be evaluated when each of its vars is bound by an earlier expression, or
 * local to it: not a var of the body around it. As in OPA, a ref in the same expression does not bind the vars of a
 * comprehension.
 */
@Rego4kVolatile fun Safety.evaluable(t: Term, isBound: (String) -> Boolean): Boolean = evaluable(t, isBound) { closureReady(it, isBound) }

/** Returns true if all [items] can be evaluated in some order. See [rego4k.ast.traversals.evaluableAll]. */
@Rego4kVolatile fun Safety.evaluableAll(items: List<Term>, isBound: (String) -> Boolean): Boolean =
    evaluableAll(items, isBound) { closureReady(it, isBound) }

private fun Safety.closureReady(t: Term, isBound: (String) -> Boolean): Boolean =
    mutableSetOf<String>().also { collectVars(t, it, true) }.all { it !in bodyLocals || isBound(it) }

/** For `with f as g`: returns true if [t] names a builtin or a user function. */
@Rego4kVolatile fun Safety.namesFunction(t: Term): Boolean = when {
    t is Var -> arity(t.name) != null
    t is Ref && t.head is Var && t.path.all { it is Scalar && it.value is Str } -> arity(refToName(t)) != null
    else -> false
}

package rego4k.compiler.checks.safevars

import rego4k.ast.Expr
import java.util.Collections
import java.util.IdentityHashMap
import rego4k.optins.Rego4kVolatile

/**
 * The terms that [Expansion] moves into expressions of their own. OPA checks the calls of `print` ([PrintCalls]) before
 * it moves most of these terms, so the check must see the expressions as OPA sees them. The sets hold the expressions
 * themselves, not equal copies.
 */
@Rego4kVolatile class Moves {
    /**
     * The expressions that compute a term of the head of a rule or the domain of `every`. OPA's check of `print`
     * examines their closures apart from the body around them.
     */
    val detached: MutableSet<Expr> = Collections.newSetFromMap(IdentityHashMap())

    /**
     * The expressions that [Expansion] moved out of the expression after them. OPA examines them as a part of that
     * expression: they do not bind vars for the closures of that expression.
     */
    val moved: MutableSet<Expr> = Collections.newSetFromMap(IdentityHashMap())

    /**
     * The new vars of a `with` value, and of a call or a composite at the head of a ref, for example `f(x)` in `f(x)[0]`.
     * OPA moves these terms after its check of `print`. Before, such a term binds no vars if one of its vars is unsafe.
     */
    val held = HashSet<String>()
}

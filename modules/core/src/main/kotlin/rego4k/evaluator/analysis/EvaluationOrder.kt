package rego4k.evaluator.analysis

import rego4k.ast.traversals.evaluable
import rego4k.ast.traversals.refPathVars
import rego4k.ast.traversals.walk
import rego4k.ast.terms.*
import rego4k.evaluator.contexts.Env
import rego4k.optins.Rego4kVolatile

// The order of evaluation of terms: the terms that can be evaluated now, and the terms that need a nested call.

/**
 * Returns true if [t] can be evaluated to values now, with the vars that are bound in [env]. The compiler orders the
 * bodies with the same rule ([rego4k.ast.traversals.evaluable]). A comprehension can always be evaluated:
 * the compiler made sure that its vars are bound or local.
 */
@Rego4kVolatile fun canEval(t: Term, env: Env): Boolean = evaluable(t, env::isBound) { true }

/**
 * True if a loop can evaluate [t]: the evaluation of [t] binds no var (each var in a ref path of [t] is bound), and
 * does not read rules. A term that reads rules continues the evaluation at the first value of the rules, as in OPA
 * (see [readsRules]).
 */
@Rego4kVolatile fun evaluatesInLoop(t: Term, env: Env) = refPathVars(t).all { env.isBound(it) } && !readsRules(t)

/** Returns true if [t] has a call or a template string outside a comprehension. OPA makes a template string a call. */
@Rego4kVolatile fun hasNestedCall(t: Term): Boolean {
    walk(t) { part ->
        when (part) {
            is Call, is TemplateString -> return true
            is Ref -> listOf(part.head) + part.path
            is ArrayTerm -> part.items
            is SetTerm -> part.items
            is ObjectTerm -> part.entries.flatMap { it.toList() }
            is Var, is Scalar, is ArrayCompr, is SetCompr, is ObjectCompr -> emptyList()
        }
    }
    return false
}

/**
 * Returns true if the evaluation of [t] can evaluate rules: [t] has a ref into `data` or a call of a user function,
 * outside a comprehension. OPA continues the evaluation at the first value of complete rules and functions, before it
 * evaluates their other solutions. Thus the errors of the continuation come before a conflict of the rules.
 *
 * ```rego
 * [data.example.r, 1]       # true
 * count(input.xs)           # false
 * [x | x := data.p.r]       # false: OPA evaluates a comprehension in full before it continues
 * ```
 */
@Rego4kVolatile fun readsRules(t: Term): Boolean {
    walk(t) { part ->
        when (part) {
            is Var -> if (part.name == "data") return true else emptyList()
            is Ref -> listOf(part.head) + part.path
            is Call -> if (part.opName.startsWith("data.")) return true else part.args
            is ArrayTerm -> part.items
            is SetTerm -> part.items
            is ObjectTerm -> part.entries.flatMap { it.toList() }
            is TemplateString -> part.parts.filterIsInstance<Term>()
            is Scalar, is ArrayCompr, is SetCompr, is ObjectCompr -> emptyList()
        }
    }
    return false
}

package rego4k.compiler.checks.safevars.vars

import rego4k.ast.Expr
import rego4k.ast.With
import rego4k.ast.terms.*
import rego4k.ast.traversals.walk
import rego4k.optins.Rego4kVolatile

// The vars that OPA's safety check examines, and the vars that an expression binds (`outputVarsForExpr` in OPA).
// A closure (a comprehension, a template string, a `not { }` body, an `every` body or a block) has its own check.

/** How a walk collects the vars of a term. The walk never enters a closure, and it never collects the name of a called function. */
@Rego4kVolatile enum class VarWalk(val refHeads: Boolean, val objectKeys: Boolean, val sets: Boolean) {
    /** All the vars outside closures: OPA's `SafetyCheckVisitorParams`. */
    SAFETY(true, true, true),

    /** The vars that a value binds when it unifies as a pattern. */
    PATTERN(false, false, true),

    /** The vars of the arguments of a call. */
    ARGS(false, false, false),
}

@Rego4kVolatile fun vars(t: Term, kind: VarWalk, out: MutableSet<String> = mutableSetOf()): MutableSet<String> {
    walk(t) { part ->
        when (part) {
            is Var -> { out += part.name; emptyList() }
            is Scalar, is ArrayCompr, is SetCompr, is ObjectCompr, is TemplateString -> emptyList()
            is Ref -> if (kind.refHeads) listOf(part.head) + part.path else part.path
            is ArrayTerm -> part.items
            is SetTerm -> if (kind.sets) part.items else emptyList()
            is ObjectTerm -> part.entries.flatMap { (k, v) -> if (kind.objectKeys) listOf(k, v) else listOf(v) }
            is Call -> part.args
        }
    }
    return out
}

/** The vars of [e] that must be safe (see [ExprVars.safetyVars]). */
@Rego4kVolatile fun safetyVars(e: Expr, out: MutableSet<String> = mutableSetOf()): MutableSet<String> = out.apply { addAll(ExprVars().safetyVars(e)) }

/** The vars of a `with` modifier. The head of a ref is not a var: `with count as object.get` has no vars. */
@Rego4kVolatile fun withVars(w: With, out: MutableSet<String> = mutableSetOf()): MutableSet<String> {
    w.target.path.forEach { vars(it, VarWalk.SAFETY, out) }
    when (val v = w.value) {
        is Ref -> v.path.forEach { vars(it, VarWalk.SAFETY, out) }
        else -> vars(v, VarWalk.SAFETY, out)
    }
    return out
}

/** All the vars of [t], in closures too. */
@Rego4kVolatile fun allVars(t: Term, out: MutableSet<String> = mutableSetOf()): MutableSet<String> = out.also { ExprVars().allVars(t, it) }

/** All the vars of [e]: the vars of its kind, of nested bodies and of its `with` modifiers. */
@Rego4kVolatile fun allVars(e: Expr, out: MutableSet<String> = mutableSetOf()): MutableSet<String> = out.apply { addAll(ExprVars().allVars(e)) }

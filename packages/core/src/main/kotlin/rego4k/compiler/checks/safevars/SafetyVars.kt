package rego4k.compiler.checks.safevars

import rego4k.ast.Expr
import rego4k.ast.With
import rego4k.ast.exprkinds.Block
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.Logic
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.SomeDecl
import rego4k.ast.exprkinds.SomeIn
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.*

// The vars that OPA's safety check examines, and the vars that an expression binds (`outputVarsForExpr` in OPA).
// A closure (a comprehension, a template string, a `not { }` body, an `every` body or a block) has its own check.

/** How a walk collects the vars of a term. The walk never enters a closure, and it never collects the name of a called function. */
internal enum class VarWalk(val refHeads: Boolean, val objectKeys: Boolean, val sets: Boolean) {
    /** All the vars outside closures: OPA's `SafetyCheckVisitorParams`. */
    SAFETY(true, true, true),

    /** The vars that a value binds when it unifies as a pattern. */
    PATTERN(false, false, true),

    /** The vars of the arguments of a call. */
    ARGS(false, false, false),
}

internal fun vars(t: Term, walk: VarWalk, out: MutableSet<String> = mutableSetOf()): MutableSet<String> {
    when (t) {
        is Var -> out += t.name
        is Scalar, is ArrayCompr, is SetCompr, is ObjectCompr, is TemplateString -> {}
        is Ref -> { if (walk.refHeads) vars(t.head, walk, out); t.path.forEach { vars(it, walk, out) } }
        is ArrayTerm -> t.items.forEach { vars(it, walk, out) }
        is SetTerm -> if (walk.sets) t.items.forEach { vars(it, walk, out) }
        is ObjectTerm -> t.entries.forEach { (k, v) -> if (walk.objectKeys) vars(k, walk, out); vars(v, walk, out) }
        is Call -> t.args.forEach { vars(it, walk, out) }
    }
    return out
}

/**
 * The vars of [e] that must be safe: the vars outside closures, and the vars of an operand of `not`, `and` or `or`
 * without braces.
 */
internal fun safetyVars(e: Expr, out: MutableSet<String> = mutableSetOf()): MutableSet<String> {
    when (val k = e.kind) {
        is TermExpr -> vars(k.term, VarWalk.SAFETY, out)
        is SomeDecl, is Block -> {}
        is SomeIn -> listOfNotNull(k.key, k.value, k.collection).forEach { vars(it, VarWalk.SAFETY, out) }
        is Every -> vars(k.domain, VarWalk.SAFETY, out)
        is Logic -> listOf(k.left, k.right).forEach { if (it.kind !is Block) safetyVars(it, out) }
        is Not -> if (k.expr.kind !is Block) safetyVars(k.expr, out)
    }
    e.with.forEach { withVars(it, out) }
    return out
}

/** The vars of a `with` modifier. The head of a ref is not a var: `with count as object.get` has no vars. */
internal fun withVars(w: With, out: MutableSet<String> = mutableSetOf()): MutableSet<String> {
    w.target.path.forEach { vars(it, VarWalk.SAFETY, out) }
    when (val v = w.value) {
        is Ref -> v.path.forEach { vars(it, VarWalk.SAFETY, out) }
        else -> vars(v, VarWalk.SAFETY, out)
    }
    return out
}

/** All the vars in the closures of [e], at any depth. A `not { }` body is a closure, but `not expr` is not. */
internal fun closureVars(e: Expr): Set<String> {
    val out = mutableSetOf<String>()
    fun closures(t: Term) {
        when (t) {
            is ArrayCompr, is SetCompr, is ObjectCompr, is TemplateString -> allVars(t, out)
            is Var, is Scalar -> {}
            is Ref -> { closures(t.head); t.path.forEach(::closures) }
            is ArrayTerm -> t.items.forEach(::closures)
            is SetTerm -> t.items.forEach(::closures)
            is ObjectTerm -> t.entries.forEach { closures(it.first); closures(it.second) }
            is Call -> t.args.forEach(::closures)
        }
    }
    when (val k = e.kind) {
        is TermExpr -> closures(k.term)
        is SomeDecl -> {}
        is SomeIn -> listOfNotNull(k.key, k.value, k.collection).forEach(::closures)
        is Every -> { closures(k.domain); k.body.forEach { allVars(it, out) } }
        is Block -> k.body.forEach { allVars(it, out) }
        is Logic -> { allVars(k.left, out); allVars(k.right, out) }
        is Not -> if (k.expr.kind is Block) allVars(k.expr, out) else out += closureVars(k.expr)
    }
    e.with.forEach { closures(it.target); closures(it.value) }
    return out
}

/** All the vars of [t], in closures too. */
internal fun allVars(t: Term, out: MutableSet<String> = mutableSetOf()): MutableSet<String> {
    when (t) {
        is Var -> out += t.name
        is Scalar -> {}
        is Ref -> { allVars(t.head, out); t.path.forEach { allVars(it, out) } }
        is ArrayTerm -> t.items.forEach { allVars(it, out) }
        is SetTerm -> t.items.forEach { allVars(it, out) }
        is ObjectTerm -> t.entries.forEach { allVars(it.first, out); allVars(it.second, out) }
        is Call -> t.args.forEach { allVars(it, out) }
        is TemplateString -> t.parts.forEach { if (it is Term) allVars(it, out); if (it is Expr) allVars(it, out) }
        is ArrayCompr -> { allVars(t.head, out); t.body.forEach { allVars(it, out) } }
        is SetCompr -> { allVars(t.head, out); t.body.forEach { allVars(it, out) } }
        is ObjectCompr -> { allVars(t.key, out); allVars(t.value, out); t.body.forEach { allVars(it, out) } }
    }
    return out
}

/** All the vars of [e]: the vars of its kind, of nested bodies and of its `with` modifiers. */
internal fun allVars(e: Expr, out: MutableSet<String> = mutableSetOf()): MutableSet<String> {
    when (val k = e.kind) {
        is TermExpr -> allVars(k.term, out)
        is SomeDecl -> k.vars.forEach { allVars(it, out) }
        is SomeIn -> listOfNotNull(k.key, k.value, k.collection).forEach { allVars(it, out) }
        is Every -> { listOfNotNull(k.key, k.value, k.domain).forEach { allVars(it, out) }; k.body.forEach { allVars(it, out) } }
        is Block -> k.body.forEach { allVars(it, out) }
        is Logic -> { allVars(k.left, out); allVars(k.right, out) }
        is Not -> allVars(k.expr, out)
    }
    e.with.forEach { allVars(it.target, out); allVars(it.value, out) }
    return out
}

/**
 * The vars that [e] binds when the vars for which [isSafe] is true are bound. A negated expression binds no vars, and
 * the vars of its `with` modifiers must be safe. [arity] gives the number of args of a function, or null for an unknown
 * function. The vars are safety vars of [e] (see [safetyVars]). The function gets the safe vars as a function, so that a
 * caller can add vars to them without a copy.
 */
internal fun outputVars(e: Expr, isSafe: (String) -> Boolean, arity: (String) -> Int?): Set<String> {
    if (e.with.any { !withVars(it).all(isSafe) }) return emptySet()
    return when (val k = e.kind) {
        is TermExpr -> {
            val t = k.term
            if (t is Call) when (t.opName) {
                "eq", "assign" -> equalityOutputs(t.args[0], t.args[1], isSafe, assignment = t.opName == "assign")
                else -> callOutputs(t, isSafe, arity)
            } else termOutputs(t, isSafe)
        }
        is Every -> termOutputs(k.domain, isSafe)
        is SomeDecl, is SomeIn, is Block, is Logic, is Not -> emptySet()
    }
}


/**
 * The vars that `a = b` or `a := b` binds (`outputVarsForExprEq` in OPA). The basis of the unification is the safe
 * vars and the outputs of the two terms, without the vars of [a] for an assignment. The function does not copy the safe vars,
 * so the cost depends only on the size of the expression.
 */
private fun equalityOutputs(a: Term, b: Term, isSafe: (String) -> Boolean, assignment: Boolean): Set<String> {
    val outputs = termOutputs(a, isSafe) + termOutputs(b, isSafe)
    val assigned = if (assignment) vars(a, VarWalk.SAFETY) else emptySet()
    val inBasis = { v: String -> (isSafe(v) || v in outputs) && v !in assigned }
    return (outputs.filter(inBasis) + Unifier(inBasis).apply { unify(a, b) }.unified).filterTo(mutableSetOf()) { !isSafe(it) }
}

private fun callOutputs(call: Call, isSafe: (String) -> Boolean, arity: (String) -> Int?): Set<String> {
    val n = arity(call.opName)?.takeIf { it >= 0 } ?: return emptySet()
    val output = termOutputs(call, isSafe)
    if (call.args.size <= n) return output
    val inputs = mutableSetOf<String>().also { s -> call.args.take(n).forEach { vars(it, VarWalk.ARGS, s) } }
    if (!inputs.all { it in output || isSafe(it) }) return emptySet()
    return output + mutableSetOf<String>().also { s -> call.args.drop(n).forEach { vars(it, VarWalk.ARGS, s) } }
}

/** The vars in the paths of refs that the evaluator enumerates: a ref with a safe head binds the vars of its path. */
private fun termOutputs(t: Term, isSafe: (String) -> Boolean): Set<String> {
    val out = mutableSetOf<String>()
    fun walk(t: Term) {
        when (t) {
            is Ref -> {
                // The walk does not enter a ref with an unsafe head, as in OPA.
                if (isRefSafe(t, isSafe)) {
                    t.path.forEach { vars(it, VarWalk.PATTERN, out) }
                    walk(t.head); t.path.forEach(::walk)
                }
            }
            is ArrayTerm -> t.items.forEach(::walk)
            is SetTerm -> t.items.forEach(::walk)
            is ObjectTerm -> t.entries.forEach { walk(it.first); walk(it.second) }
            is Call -> t.args.forEach(::walk)
            else -> {}
        }
    }
    walk(t)
    return out
}

private fun isRefSafe(ref: Ref, isSafe: (String) -> Boolean): Boolean = when (val h = ref.head) {
    is Var -> isSafe(h.name)
    else -> vars(h, VarWalk.SAFETY).all(isSafe)
}

/**
 * The vars that the unification of two terms binds (`Unify` in OPA). A var is bound if the other side is safe.
 * [inBasis] tells if a var is safe before the unification.
 */
private class Unifier(val inBasis: (String) -> Boolean) {
    val unified = mutableSetOf<String>()
    private val unknown = HashMap<String, MutableSet<String>>()

    private fun isSafe(v: String) = inBasis(v) || v in unified

    private fun safeTerm(t: Term) = when (t) {
        is Ref -> isRefSafe(t, inBasis)
        is Call -> vars(t, VarWalk.SAFETY).all(inBasis)
        else -> false
    }

    fun unify(a: Term, b: Term) {
        when (a) {
            is Var -> when (b) {
                is Var -> when {
                    isSafe(b.name) -> markSafe(a.name)
                    isSafe(a.name) -> markSafe(b.name)
                    else -> { markUnknown(a.name, b.name); markUnknown(b.name, a.name) }
                }
                is ArrayTerm, is ObjectTerm -> unifyAll(a.name, b)
                is Ref, is Call -> if (safeTerm(b)) markSafe(a.name)
                else -> markSafe(a.name)
            }
            is Ref, is Call -> if (safeTerm(a)) when (b) {
                is Var -> markSafe(b.name)
                is ArrayTerm, is ObjectTerm -> markAllSafe(b)
                else -> {}
            }
            is ArrayCompr -> when (b) { is Var -> markSafe(b.name); is ArrayTerm -> markAllSafe(b); else -> {} }
            is ObjectCompr -> when (b) { is Var -> markSafe(b.name); is ObjectTerm -> markAllSafe(b); else -> {} }
            is SetCompr -> if (b is Var) markSafe(b.name)
            is ArrayTerm -> when (b) {
                is Var -> unifyAll(b.name, a)
                is ArrayCompr, is ObjectCompr, is SetCompr -> markAllSafe(a)
                is Ref, is Call -> if (safeTerm(b)) markAllSafe(a)
                is ArrayTerm -> if (a.items.size == b.items.size) a.items.zip(b.items).forEach { (x, y) -> unify(x, y) }
                else -> {}
            }
            is ObjectTerm -> when (b) {
                is Var -> unifyAll(b.name, a)
                is Ref, is Call -> if (safeTerm(b)) markAllSafe(a)
                is ObjectTerm -> {
                    val am = a.entries.toMap()
                    val bm = b.entries.toMap()
                    if (am.size == bm.size) am.entries.sortedBy { it.key.toString() }.forEach { (k, v) -> bm[k]?.let { unify(v, it) } }
                }
                else -> {}
            }
            else -> if (b is Var) markSafe(b.name)
        }
    }

    private fun markAllSafe(t: Term) = vars(t, VarWalk.PATTERN).forEach { markSafe(it) }

    private fun markSafe(v: String) {
        unified += v
        unknown.remove(v)?.forEach { markSafe(it) }
        unknown.entries.toList().forEach { (w, deps) ->
            if (deps.remove(v) && deps.isEmpty() && w in unknown) { unknown.remove(w); markSafe(w) }
        }
    }

    private fun markUnknown(a: String, b: String) {
        unknown.getOrPut(a) { mutableSetOf() } += b
    }

    private fun unifyAll(v: String, t: Term) {
        if (isSafe(v)) markAllSafe(t) else {
            val unsafe = vars(t, VarWalk.PATTERN).filter { !isSafe(it) }
            if (unsafe.isEmpty()) markSafe(v) else unsafe.forEach { markUnknown(v, it) }
        }
    }
}

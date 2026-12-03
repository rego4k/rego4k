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
import rego4k.ast.traversals.parts
import rego4k.ast.traversals.walk
import java.util.IdentityHashMap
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

/**
 * The vars of the expressions of one check. It keeps the safety vars and all the vars of each expression that it
 * examined. A check examines a nested body, for example an operand of `or` or a `not { }` body, again with each body
 * around it. With one [ExprVars] for the whole check, the walk of each expression occurs only one time. Thus the time of
 * the check grows linearly with the depth of the nesting, and not with its square.
 */
@Rego4kVolatile class ExprVars {
    private val safety = IdentityHashMap<Expr, Set<String>>(4)
    private val all = IdentityHashMap<Expr, Set<String>>(4)

    /**
     * The vars of [e] that must be safe: the vars outside closures, and the vars of an operand of `not`, `and` or `or`
     * without braces. It is deep-recursive, so a chain of 10000 `and` does not overflow the stack.
     */
    fun safetyVars(e: Expr): Set<String> = safetyVarsOf(e)

    private val safetyVarsOf = DeepRecursiveFunction<Expr, Set<String>> { x ->
        safety[x] ?: mutableSetOf<String>().also { out ->
            when (val k = x.kind) {
                is TermExpr -> vars(k.term, VarWalk.SAFETY, out)
                is SomeDecl, is Block -> {}
                is SomeIn -> listOfNotNull(k.key, k.value, k.collection).forEach { vars(it, VarWalk.SAFETY, out) }
                is Every -> vars(k.domain, VarWalk.SAFETY, out)
                is Logic -> listOf(k.left, k.right).forEach { if (it.kind !is Block) out += callRecursive(it) }
                is Not -> if (k.expr.kind !is Block) out += callRecursive(k.expr)
            }
            x.with.forEach { withVars(it, out) }
            safety[x] = out
        }
    }

    /** All the vars in the closures of [e], at any depth. A `not { }` body is a closure, but `not expr` is not. */
    fun closureVars(e: Expr): Set<String> {
        val out = mutableSetOf<String>()
        fun closures(t: Term) = walk(t) { part ->
            when (part) {
                is ArrayCompr, is SetCompr, is ObjectCompr, is TemplateString -> { allVars(part, out); emptyList() }
                is Var, is Scalar -> emptyList()
                is Ref -> listOf(part.head) + part.path
                is ArrayTerm -> part.items
                is SetTerm -> part.items
                is ObjectTerm -> part.entries.flatMap { it.toList() }
                is Call -> part.args
            }
        }
        when (val k = e.kind) {
            is TermExpr -> closures(k.term)
            is SomeDecl -> {}
            is SomeIn -> listOfNotNull(k.key, k.value, k.collection).forEach(::closures)
            is Every -> { closures(k.domain); k.body.forEach { out += allVars(it) } }
            is Block -> k.body.forEach { out += allVars(it) }
            is Logic -> { out += allVars(k.left); out += allVars(k.right) }
            is Not -> out += if (k.expr.kind is Block) allVars(k.expr) else closureVars(k.expr)
        }
        e.with.forEach { closures(it.target); closures(it.value) }
        return out
    }

    /** All the vars of [t], in closures too. */
    fun allVars(t: Term, out: MutableSet<String>) = walk<Any>(t) { part -> if (part is Expr) { out += allVars(part); emptyList() } else termParts(part as Term, out) }

    /** All the vars of [e]: the vars of its kind, of nested bodies and of its `with` modifiers. */
    fun allVars(e: Expr): Set<String> = allVarsOf(e)

    /** The function of [allVars]. It is deep-recursive, so 10000 nested bodies do not overflow the stack. */
    private val allVarsOf = DeepRecursiveFunction<Expr, Set<String>> { e ->
        all[e] ?: mutableSetOf<String>().also { out ->
            walk<Any>(e) { part ->
                when {
                    part === e -> e.parts()
                    part is Expr -> { out += callRecursive(part); emptyList() }
                    else -> termParts(part as Term, out)
                }
            }
            all[e] = out
        }
    }

    /** Adds [t] to [out] if it is a var. Returns the parts of [t]. The names of the functions that it calls are not vars. */
    private fun termParts(t: Term, out: MutableSet<String>): List<Any> = when (t) {
        is Var -> { out += t.name; emptyList() }
        is Scalar -> emptyList()
        is Ref -> listOf(t.head) + t.path
        is ArrayTerm -> t.items
        is SetTerm -> t.items
        is ObjectTerm -> t.entries.flatMap { it.toList() }
        is Call -> t.args
        is TemplateString -> t.parts.filter { it is Term || it is Expr }
        is ArrayCompr -> listOf(t.head) + t.body
        is SetCompr -> listOf(t.head) + t.body
        is ObjectCompr -> listOf(t.key, t.value) + t.body
    }
}

/**
 * The vars that [e] binds when the vars for which [isSafe] is true are bound. A negated expression binds no vars, and
 * the vars of its `with` modifiers must be safe. [arity] gives the number of args of a function, or null for an unknown
 * function. The vars are safety vars of [e] (see [safetyVars]). The function gets the safe vars as a function, so that a
 * caller can add vars to them without a copy.
 */
@Rego4kVolatile fun outputVars(e: Expr, isSafe: (String) -> Boolean, arity: (String) -> Int?): Set<String> {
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
    // Each term of the walk, and true if the vars of the path of an enclosing ref already have its pattern vars. Then the
    // pattern vars of its own path are in `out` too, so a ref nested 10000 levels deep in a path takes linear time.
    walk(t to false) { (part, covered) ->
        when (part) {
            // The walk does not enter a ref with an unsafe head, as in OPA.
            is Ref -> if (isRefSafe(part, isSafe)) {
                if (!covered) part.path.forEach { vars(it, VarWalk.PATTERN, out) }
                listOf(part.head to false) + part.path.map { it to true }
            } else emptyList()
            is ArrayTerm -> part.items.map { it to covered }
            is SetTerm -> part.items.map { it to covered }
            is ObjectTerm -> part.entries.flatMap { (k, v) -> listOf(k to false, v to covered) }
            is Call -> part.args.map { it to covered }
            else -> emptyList()
        }
    }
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

    fun unify(a: Term, b: Term) = unifyTerms(a to b)

    /** The unification of a pair of terms. It is deep-recursive, so patterns nested 10000 levels deep do not overflow the stack. */
    private val unifyTerms = DeepRecursiveFunction<Pair<Term, Term>, Unit> { (a, b) ->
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
                is ArrayTerm -> if (a.items.size == b.items.size) a.items.zip(b.items).forEach { callRecursive(it) }
                else -> {}
            }
            is ObjectTerm -> when (b) {
                is Var -> unifyAll(b.name, a)
                is Ref, is Call -> if (safeTerm(b)) markAllSafe(a)
                is ObjectTerm -> {
                    val am = a.entries.toMap()
                    val bm = b.entries.toMap()
                    if (am.size == bm.size) am.entries.sortedBy { it.key.toString() }.forEach { (k, v) -> bm[k]?.let { callRecursive(v to it) } }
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

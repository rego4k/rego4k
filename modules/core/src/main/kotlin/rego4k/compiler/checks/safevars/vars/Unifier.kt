package rego4k.compiler.checks.safevars.vars

import rego4k.ast.terms.*
import rego4k.optins.Rego4kVolatile

/**
 * The vars that the unification of two terms binds (`Unify` in OPA). A var is bound if the other side is safe.
 * [inBasis] tells if a var is safe before the unification.
 */
@Rego4kVolatile class Unifier(val inBasis: (String) -> Boolean) {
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

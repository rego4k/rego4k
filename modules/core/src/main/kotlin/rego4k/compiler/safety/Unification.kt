package rego4k.compiler.safety

import rego4k.ast.terms.*
import rego4k.ast.traversals.cyclicParts
import rego4k.ast.traversals.or
import rego4k.optins.Rego4kVolatile

/**
 * The unification of two terms in the safety order (see [unify]). The vars for which [outer] is true are bound at the
 * start. Each pair of terms that unifies adds the vars that it binds to one set ([bound]). Thus the test of a var does
 * not grow with the depth of a pattern.
 */
@Rego4kVolatile class Unification(private val safety: Safety, outer: (String) -> Boolean) {
    /** The vars that the unified pairs bind, in the order that they became bound ([trail]). */
    private val bound = LinkedHashSet<String>()
    private val trail = ArrayList<String>()
    private val isBound = outer.or { it in bound }

    /**
     * Unifies [a] and [b], and returns the vars that this binds, or null if it fails. This succeeds if at least one side
     * is evaluable and the other side is a pattern. Arrays and objects can also unify element by element, in any safe
     * order. A var also unifies with an array or object that refers to the var only in object keys (see [cyclicParts]).
     */
    fun unify(a: Term, b: Term): Set<String>? = if (pairs(a to b)) bound else null

    /**
     * The function of [unify]. It is deep-recursive, so patterns nested 10000 levels deep do not overflow the stack. The
     * search for the next pair of items keeps the vars of the pair that succeeds, so it does not unify the pair again.
     * If a pair fails, the function removes the vars that the pair added to [bound].
     */
    private val pairs: DeepRecursiveFunction<Pair<Term, Term>, Boolean> = DeepRecursiveFunction { (a, b) ->
        if (safety.evaluable(a, isBound)) {
            val refsOfA = refOutputs(a, isBound)
            val afterA = isBound.or { it in refsOfA }
            if (safety.evaluable(b, afterA)) return@DeepRecursiveFunction bind(refsOfA + refOutputs(b, afterA))
            val o = mutableSetOf<String>()
            if (safety.unifyOutputs(b, afterA, o) != null) return@DeepRecursiveFunction bind(refsOfA + o)
        }
        if (safety.evaluable(b, isBound)) {
            val refsOfB = refOutputs(b, isBound)
            val o = mutableSetOf<String>()
            if (safety.unifyOutputs(a, isBound.or { it in refsOfB }, o) != null) return@DeepRecursiveFunction bind(refsOfB + o)
        }
        if (a is ArrayTerm && b is ArrayTerm && a.items.size == b.items.size) {
            val pending = a.items.zip(b.items).toMutableList()
            while (pending.isNotEmpty()) {
                var unified = -1
                for ((i, pair) in pending.withIndex()) {
                    val mark = trail.size
                    if (callRecursive(pair)) { unified = i; break }
                    unbind(mark)
                }
                if (unified < 0) return@DeepRecursiveFunction false
                pending.removeAt(unified)
            }
            return@DeepRecursiveFunction true
        }
        if (a is ObjectTerm && b is ObjectTerm && a.entries.size == b.entries.size) {
            val bm = b.entries.toMap()
            val pairs = a.entries.map { (k, v) -> v to (bm[k] ?: return@DeepRecursiveFunction false) }
            return@DeepRecursiveFunction callRecursive(ArrayTerm(pairs.map { it.first }) to ArrayTerm(pairs.map { it.second }))
        }
        for ((v, t) in listOf(a to b, b to a)) {
            val parts = (v as? Var)?.takeIf { !isBound(it.name) }?.let { cyclicParts(it.name, t) } ?: continue
            if (safety.evaluableAll(parts, isBound)) return@DeepRecursiveFunction bind(parts.flatMap { refOutputs(it, isBound) } + v.name)
        }
        false
    }

    /** Adds [vars] to [bound]. Returns true, the result of a pair that unifies. */
    private fun bind(vars: Collection<String>): Boolean {
        vars.forEach { if (bound.add(it)) trail += it }
        return true
    }

    /** Removes the vars that became bound after the first [mark] vars of [trail]. */
    private fun unbind(mark: Int) {
        while (trail.size > mark) bound.remove(trail.removeLast())
    }
}

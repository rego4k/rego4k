package rego4k.partial.copypropagation

import rego4k.ast.terms.Term
import rego4k.ast.terms.Var

/** A set of vars that unify with each other, and the constant that they unify with, or null. The [key] names the set. */
class Root(val key: Var) {
    var constant: Term? = null

    /** The constant of the set, or else its key. */
    fun value(): Term = constant ?: key

    /** Sets the [c] constant. Returns false if the set has another constant. */
    fun setConstant(c: Term): Boolean {
        if (constant != null && constant != c) return false
        constant = c
        return true
    }
}

/** The disjoint sets of vars of OPA's copy propagation (`unionFind`). [rank] chooses the new root of two sets, first. */
class UnionFind(private val rank: (Root, Root) -> Pair<Root, Root>) {
    private val parents = HashMap<Var, Var>()
    private val roots = HashMap<Var, Root>()

    fun makeSet(v: Var): Root = find(v) ?: Root(v).also {
        parents[v] = v
        roots[v] = it
    }

    fun find(v: Var): Root? {
        val parent = parents[v] ?: return null
        return if (parent == v) roots[v] else find(parent)
    }

    /** Merges the sets of [a] and [b]. Returns null if their constants differ. */
    fun merge(a: Var, b: Var): Root? {
        val x = makeSet(a)
        val y = makeSet(b)
        if (x === y) return x
        val (r1, r2) = rank(x, y)
        parents[r2.key] = r1.key
        roots.remove(r2.key)
        val c1 = r1.constant
        val c2 = r2.constant
        if (c1 != null && c2 != null && c1 != c2) return null
        if (c1 == null) r1.constant = c2
        return r1
    }
}

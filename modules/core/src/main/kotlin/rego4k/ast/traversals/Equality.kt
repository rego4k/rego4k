package rego4k.ast.traversals

import rego4k.ast.Expr
import rego4k.ast.With
import rego4k.ast.exprkinds.*
import rego4k.ast.terms.*

// The equality of the nodes of the AST. A node that holds other nodes computes its hash when it is made, from the
// hashes of its parts. Thus the hash needs no recursion. A loop with a stack compares two nodes, not a recursion. Thus
// a term nested 10000 levels deep does not use the stack of the thread in proportion to its depth.

/**
 * Returns true if [a] and [b] are nodes of the same kind, with equal parts at each depth.
 * This is the `equals` of each node that holds other nodes. The location of a term does not take part.
 */
internal fun equalNodes(a: Any, b: Any): Boolean {
    // The pairs of parts that the loop must compare.
    val pending = ArrayDeque<Pair<Any?, Any?>>()
    pending.addLast(a to b)
    while (pending.isNotEmpty()) {
        val (x, y) = pending.removeLast()
        if (x === y) continue
        val xParts = x?.let(::parts)
        val yParts = y?.let(::parts)
        if (xParts == null || yParts == null) {
            if (x != y) return false
        } else {
            val sameKind = x is List<*> && y is List<*> || x.javaClass == y.javaClass
            if (!sameKind || x.hashCode() != y.hashCode() || xParts.size != yParts.size) return false
            xParts.indices.forEach { pending.addLast(xParts[it] to yParts[it]) }
        }
    }
    return true
}

/**
 * The parts of [node] that take part in its equality, or null if [node] holds no other nodes. The `equals` of a node
 * without parts is not a recursion: for example a var, a scalar, a string of a template string and a location.
 */
private fun parts(node: Any): List<Any?>? = when (node) {
    is List<*> -> node
    is Pair<*, *> -> node.toList()
    is Ref -> listOf(node.head, node.path)
    is Call -> listOf(node.op, node.args)
    is ArrayTerm -> node.items
    is SetTerm -> node.items
    is ObjectTerm -> node.entries
    is TemplateString -> node.parts
    is ArrayCompr -> listOf(node.head, node.body)
    is SetCompr -> listOf(node.head, node.body)
    is ObjectCompr -> listOf(node.key, node.value, node.body)
    is Expr -> listOf(node.kind, node.with, node.location)
    is With -> listOf(node.target, node.value)
    is TermExpr -> listOf(node.term)
    is SomeIn -> listOf(node.key, node.value, node.collection)
    is Every -> listOf(node.key, node.value, node.domain, node.body)
    is Block -> node.body
    is Not -> listOf(node.expr)
    is Logic -> listOf(node.left, node.right)
    else -> null
}

package rego4k.ast.traversals

import rego4k.ast.exprkinds.Block
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.Logic
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.SomeDecl
import rego4k.ast.exprkinds.SomeIn
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.*
import rego4k.ast.Expr
import rego4k.parser.body

// The vars that terms and expressions refer to. `input` and `data` are not vars.

/** Adds the vars of [t] to [out]. If [includeClosures] is true, this includes the vars of comprehensions in [t]. */
internal fun collectVars(t: Term, out: MutableSet<String>, includeClosures: Boolean) =
    VarCollection(out).collect(VarCollection.Pending(t, includeClosures))

/**
 * Adds the vars of [e] to [out], in the order that they occur.
 * - If [deep] is true, this includes the vars in comprehensions and in nested bodies (`every`, blocks, `and`, `or`).
 * - If [declarations] is true, this includes the vars that `some x` declares. With [deep], it also includes the
 *   key and value vars of `every`.
 */
internal fun collectVars(e: Expr, out: MutableSet<String>, deep: Boolean, declarations: Boolean) =
    VarCollection(out).collect(VarCollection.Pending(e, deep, declarations))

/**
 * The walk of [collectVars]. A loop with a stack visits the terms and the expressions, not a recursion. Thus a deep
 * term, for example a chain of 10000 operators, does not use the stack of the thread in proportion to its depth.
 */
private class VarCollection(private val out: MutableSet<String>) {
    /**
     * A term or an expression that the walk must visit, with the options of its walk: [deep] (for a term: the vars of
     * comprehensions) and [declarations]. See [collectVars].
     */
    class Pending(val node: Any, val deep: Boolean, val declarations: Boolean = true)

    /** Visits [first] and its parts, in the order of the source. The next node to visit is at the end of the stack. */
    fun collect(first: Pending) {
        val stack = ArrayDeque(listOf(first))
        while (stack.isNotEmpty()) {
            val p = stack.removeLast()
            val parts = if (p.node is Term) visit(p.node, p.deep) else visit(p.node as Expr, p.deep, p.declarations)
            parts.asReversed().forEach(stack::addLast)
        }
    }

    /** Adds [t] to [out] if it is a var. Returns the parts of [t] that the walk visits after it. */
    private fun visit(t: Term, includeClosures: Boolean): List<Pending> {
        fun terms(ts: List<Term>) = ts.map { Pending(it, includeClosures) }
        fun closure(head: List<Term>, body: List<Expr>) =
            if (includeClosures) head.map { Pending(it, true) } + body.map { Pending(it, deep = true, declarations = true) } else emptyList()
        return when (t) {
            is Var -> { if (t.name != "input" && t.name != "data") out += t.name; emptyList() }
            is Scalar -> emptyList()
            is Ref -> terms(listOf(t.head) + t.path)
            is ArrayTerm -> terms(t.items)
            is SetTerm -> terms(t.items)
            is ObjectTerm -> terms(t.entries.flatMap { it.toList() })
            is Call -> terms(t.args)
            // An expression of a template string is a term with `with` modifiers.
            is TemplateString -> t.parts.mapNotNull { if (it is Term || it is Expr) Pending(it, includeClosures) else null }
            is ArrayCompr -> closure(listOf(t.head), t.body)
            is SetCompr -> closure(listOf(t.head), t.body)
            is ObjectCompr -> closure(listOf(t.key, t.value), t.body)
        }
    }

    /** Adds the vars that [e] declares to [out], if [declarations] is true. Returns the parts of [e] that the walk visits. */
    private fun visit(e: Expr, deep: Boolean, declarations: Boolean): List<Pending> {
        fun terms(ts: List<Term>) = ts.map { Pending(it, deep) }
        fun exprs(es: List<Expr>) = es.map { Pending(it, deep, declarations) }
        val parts = when (val k = e.kind) {
            is TermExpr -> terms(listOf(k.term))
            is SomeDecl -> { if (declarations) k.vars.forEach { out += it.name }; emptyList() }
            is SomeIn -> terms(listOfNotNull(k.key, k.value, k.collection))
            is Every -> (if (deep && declarations) listOfNotNull(k.key, k.value).map { Pending(it, true) } else emptyList()) +
                terms(listOf(k.domain)) + (if (deep) exprs(k.body) else emptyList())
            is Block -> if (deep) exprs(k.body) else emptyList()
            is Not -> exprs(listOf(k.expr))
            is Logic -> if (deep) exprs(listOf(k.left, k.right)) else emptyList()
        }
        return parts + terms(e.with.map { it.value })
    }
}

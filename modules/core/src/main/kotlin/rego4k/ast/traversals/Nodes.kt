package rego4k.ast.traversals

import rego4k.ast.Expr
import rego4k.ast.Rule
import rego4k.ast.exprkinds.*
import rego4k.ast.terms.*
import rego4k.optins.Rego4kVolatile

// The terms and the expressions of a rule, at each depth. A loop with a stack walks the rule, not a recursion. Thus a
// deep term, for example a chain of 10000 operators, does not use the stack of the thread in proportion to its depth.

/**
 * Each term of the rule, at each depth: the terms of the head, the body, the `with` modifiers and the `else` branches.
 * A term comes before the terms in it. For example, the ref `data.roles[x]` comes before `data`, `"roles"` and `x`.
 */
fun Rule.terms(): Sequence<Term> = nodes().filterIsInstance<Term>()

/**
 * Each expression of the rule, at each depth: the expressions of the body, of the bodies of comprehensions, `every` and
 * blocks, of `not`, of template strings and of the `else` branches. An expression comes before the expressions in it.
 */
fun Rule.exprs(): Sequence<Expr> = nodes().filterIsInstance<Expr>()

/**
 * [this] and each expression in it, at each depth: the expressions of the bodies of comprehensions, `every` and blocks,
 * of `not` and of template strings. An expression comes before the expressions in it.
 */
fun Expr.exprs(): Sequence<Expr> = nodes(listOf(this)).filterIsInstance<Expr>()

/** Each term and each expression of the rule and its `else` branches, in the order of the source. A node comes before its parts. */
fun Rule.nodes(): Sequence<Any> = nodes(generateSequence(this) { (it as? Rule.Defined)?.elseRule }.flatMap { rule ->
    val head = rule.head
    listOf(head.ref) + head.args.orEmpty() + listOfNotNull(head.key, head.value) + ((rule as? Rule.Defined)?.body ?: emptyList())
}.toList())

/**
 * Each node of [roots] and each node in them, in the order of the source. A node comes before its parts. A root is a
 * [Term] or an [Expr].
 */
@Rego4kVolatile fun nodes(roots: List<Any>): Sequence<Any> = sequence {
    // The nodes that the walk must visit. The next node is at the end.
    val pending = ArrayDeque<Any>()
    fun visitNext(parts: List<Any>) = parts.asReversed().forEach(pending::addLast)
    visitNext(roots)
    while (pending.isNotEmpty()) {
        val node = pending.removeLast()
        yield(node)
        visitNext(if (node is Term) node.parts() else (node as Expr).parts())
    }
}

/** The terms and the expressions directly in [this], in the order of the source. */
fun Term.parts(): List<Any> = when (this) {
    is Var, is Scalar -> emptyList()
    is Ref -> listOf(head) + path
    is ArrayTerm -> items
    is SetTerm -> items
    is ObjectTerm -> entries.flatMap { it.toList() }
    is Call -> listOf(op) + args
    is TemplateString -> parts.filter { it is Term || it is Expr }
    is ArrayCompr -> listOf(head) + body
    is SetCompr -> listOf(head) + body
    is ObjectCompr -> listOf(key, value) + body
}

/** The terms and the expressions directly in [this], in the order of the source: the parts of its kind, then its `with` modifiers. */
fun Expr.parts(): List<Any> = when (val k = kind) {
    is TermExpr -> listOf(k.term)
    is SomeDecl -> k.vars
    is SomeIn -> listOfNotNull(k.key, k.value, k.collection)
    is Every -> listOfNotNull(k.key, k.value, k.domain) + k.body
    is Block -> k.body
    is Not -> listOf(k.expr)
    is Logic -> listOf(k.left, k.right)
} + with.flatMap { listOf(it.target, it.value) }

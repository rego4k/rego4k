package rego4k.ast.traversals

import rego4k.ast.Expr
import rego4k.ast.Rule
import rego4k.ast.exprkinds.*
import rego4k.ast.terms.*

/**
 * Each expression of the rule, at each depth: the expressions of the body, of the bodies of comprehensions, `every` and
 * blocks, of `not`, of template strings and of the `else` branches. An expression comes before the expressions in it.
 */
fun Rule.exprs(): Sequence<Expr> = sequence {
    var rule: Rule? = this@exprs
    while (rule != null) {
        val head = rule.head
        (listOf(head.ref) + head.args.orEmpty() + listOfNotNull(head.key, head.value)).forEach { yieldAll(it.exprs()) }
        if (rule is Rule.Defined) rule.body.forEach { yieldAll(it.exprs()) }
        rule = (rule as? Rule.Defined)?.elseRule
    }
}

private fun Expr.exprs(): Sequence<Expr> = sequence {
    yield(this@exprs)
    when (val k = kind) {
        is TermExpr -> yieldAll(k.term.exprs())
        is SomeDecl -> {}
        is SomeIn -> listOfNotNull(k.key, k.value, k.collection).forEach { yieldAll(it.exprs()) }
        is Every -> {
            listOfNotNull(k.key, k.value, k.domain).forEach { yieldAll(it.exprs()) }
            k.body.forEach { yieldAll(it.exprs()) }
        }
        is Block -> k.body.forEach { yieldAll(it.exprs()) }
        is Not -> yieldAll(k.expr.exprs())
        is Logic -> { yieldAll(k.left.exprs()); yieldAll(k.right.exprs()) }
    }
    with.forEach { yieldAll(it.value.exprs()) }
}

private fun Term.exprs(): Sequence<Expr> = sequence {
    when (val t = this@exprs) {
        is Var, is Scalar -> {}
        is Ref -> { yieldAll(t.head.exprs()); t.path.forEach { yieldAll(it.exprs()) } }
        is ArrayTerm -> t.items.forEach { yieldAll(it.exprs()) }
        is SetTerm -> t.items.forEach { yieldAll(it.exprs()) }
        is ObjectTerm -> t.entries.forEach { (k, v) -> yieldAll(k.exprs()); yieldAll(v.exprs()) }
        is Call -> t.args.forEach { yieldAll(it.exprs()) }
        is TemplateString -> t.parts.forEach { part ->
            if (part is Term) yieldAll(part.exprs())
            if (part is Expr) yieldAll(part.exprs())
        }
        is ArrayCompr -> { yieldAll(t.head.exprs()); t.body.forEach { yieldAll(it.exprs()) } }
        is SetCompr -> { yieldAll(t.head.exprs()); t.body.forEach { yieldAll(it.exprs()) } }
        is ObjectCompr -> { yieldAll(t.key.exprs()); yieldAll(t.value.exprs()); t.body.forEach { yieldAll(it.exprs()) } }
    }
}

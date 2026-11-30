package rego4k.ast.traversals

import rego4k.ast.exprkinds.*
import rego4k.ast.terms.*
import rego4k.ast.Expr
import rego4k.ast.Head
import rego4k.ast.Rule
import rego4k.parser.body

/**
 * Each term of the rule, at each depth: the terms of the head, the body, the `with` modifiers and the `else` branches.
 * A term comes before the terms in it. For example, the ref `data.roles[x]` comes before `data`, `"roles"` and `x`.
 */
fun Rule.terms(): Sequence<Term> = sequence {
    var rule: Rule? = this@terms
    while (rule != null) {
        yieldAll(rule.head.terms())
        if (rule is Rule.Defined) rule.body.forEach { yieldAll(it.terms()) }
        rule = (rule as? Rule.Defined)?.elseRule
    }
}

private fun Head.terms(): Sequence<Term> =
    (listOf(ref) + args.orEmpty() + listOfNotNull(key, value)).asSequence().flatMap { it.terms() }

private fun Expr.terms(): Sequence<Term> = sequence {
    when (val k = kind) {
        is TermExpr -> yieldAll(k.term.terms())
        is SomeDecl -> k.vars.forEach { yieldAll(it.terms()) }
        is SomeIn -> listOfNotNull(k.key, k.value, k.collection).forEach { yieldAll(it.terms()) }
        is Every -> {
            listOfNotNull(k.key, k.value, k.domain).forEach { yieldAll(it.terms()) }
            k.body.forEach { yieldAll(it.terms()) }
        }
        is Block -> k.body.forEach { yieldAll(it.terms()) }
        is Not -> yieldAll(k.expr.terms())
        is Logic -> { yieldAll(k.left.terms()); yieldAll(k.right.terms()) }
    }
    with.forEach { yieldAll(it.target.terms()); yieldAll(it.value.terms()) }
}

private fun Term.terms(): Sequence<Term> = sequence {
    yield(this@terms)
    when (val t = this@terms) {
        is Var, is Scalar -> {}
        is Ref -> { yieldAll(t.head.terms()); t.path.forEach { yieldAll(it.terms()) } }
        is ArrayTerm -> t.items.forEach { yieldAll(it.terms()) }
        is SetTerm -> t.items.forEach { yieldAll(it.terms()) }
        is ObjectTerm -> t.entries.forEach { (k, v) -> yieldAll(k.terms()); yieldAll(v.terms()) }
        is Call -> { yieldAll(t.op.terms()); t.args.forEach { yieldAll(it.terms()) } }
        is TemplateString -> t.parts.forEach { part ->
            if (part is Term) yieldAll(part.terms())
            if (part is Expr) yieldAll(part.terms())
        }
        is ArrayCompr -> { yieldAll(t.head.terms()); t.body.forEach { yieldAll(it.terms()) } }
        is SetCompr -> { yieldAll(t.head.terms()); t.body.forEach { yieldAll(it.terms()) } }
        is ObjectCompr -> { yieldAll(t.key.terms()); yieldAll(t.value.terms()); t.body.forEach { yieldAll(it.terms()) } }
    }
}

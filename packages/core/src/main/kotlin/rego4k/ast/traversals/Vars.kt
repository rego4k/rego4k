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
internal fun collectVars(t: Term, out: MutableSet<String>, includeClosures: Boolean) {
    when (t) {
        is Var -> if (t.name != "input" && t.name != "data") out += t.name
        is Scalar -> {}
        is Ref -> { collectVars(t.head, out, includeClosures); t.path.forEach { collectVars(it, out, includeClosures) } }
        is ArrayTerm -> t.items.forEach { collectVars(it, out, includeClosures) }
        is SetTerm -> t.items.forEach { collectVars(it, out, includeClosures) }
        is ObjectTerm -> t.entries.forEach { collectVars(it.first, out, includeClosures); collectVars(it.second, out, includeClosures) }
        is Call -> t.args.forEach { collectVars(it, out, includeClosures) }
        is TemplateString -> t.parts.forEach {
            if (it is Term) collectVars(it, out, includeClosures)
            if (it is Expr) { collectVars((it.kind as TermExpr).term, out, includeClosures); it.with.forEach { w -> collectVars(w.value, out, includeClosures) } }
        }
        is ArrayCompr -> if (includeClosures) { collectVars(t.head, out, true); t.body.forEach { collectVars(it, out, deep = true, declarations = true) } }
        is SetCompr -> if (includeClosures) { collectVars(t.head, out, true); t.body.forEach { collectVars(it, out, deep = true, declarations = true) } }
        is ObjectCompr -> if (includeClosures) {
            collectVars(t.key, out, true); collectVars(t.value, out, true)
            t.body.forEach { collectVars(it, out, deep = true, declarations = true) }
        }
    }
}

/**
 * Adds the vars of [e] to [out], in the order that they occur.
 * - If [deep] is true, this includes the vars in comprehensions and in nested bodies (`every`, blocks, `and`, `or`).
 * - If [declarations] is true, this includes the vars that `some x` declares. With [deep], it also includes the
 *   key and value vars of `every`.
 */
internal fun collectVars(e: Expr, out: MutableSet<String>, deep: Boolean, declarations: Boolean) {
    when (val k = e.kind) {
        is TermExpr -> collectVars(k.term, out, deep)
        is SomeDecl -> if (declarations) k.vars.forEach { out += it.name }
        is SomeIn -> { k.key?.let { collectVars(it, out, deep) }; collectVars(k.value, out, deep); collectVars(k.collection, out, deep) }
        is Every -> {
            if (deep && declarations) { k.key?.let { collectVars(it, out, true) }; collectVars(k.value, out, true) }
            collectVars(k.domain, out, deep)
            if (deep) k.body.forEach { collectVars(it, out, deep, declarations) }
        }
        is Block -> if (deep) k.body.forEach { collectVars(it, out, deep, declarations) }
        is Not -> collectVars(k.expr, out, deep, declarations)
        is Logic -> if (deep) { collectVars(k.left, out, deep, declarations); collectVars(k.right, out, deep, declarations) }
    }
    e.with.forEach { collectVars(it.value, out, deep) }
}

package rego4k.evaluator.tracers

import rego4k.optins.Rego4kVolatile
import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.Rule
import rego4k.ast.exprkinds.Block
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.Logic
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.SomeDecl
import rego4k.ast.exprkinds.SomeIn
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.ArrayCompr
import rego4k.ast.terms.ArrayTerm
import rego4k.ast.terms.Call
import rego4k.ast.terms.ObjectCompr
import rego4k.ast.terms.ObjectTerm
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.SetCompr
import rego4k.ast.terms.SetTerm
import rego4k.ast.terms.TemplateString
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.evaluator.rules.indexes.OpaRewrites
import rego4k.values.RegoText
import rego4k.values.Str

/**
 * The text of a node of the compiled AST, as OPA's trace shows the node of OPA's compiled AST (`ast.Expr.String`).
 * The compiled AST of rego4k is close to OPA's, and this text gives OPA's form of the differences:
 * - `:=` is the unification `=`. In a [module], `==` is the unification `=` too, as OPA's stage `RewriteEquals` does.
 * - A call is in the prefix form, for example `plus(x, 1)`. Only the unification is infix. OPA's compiler makes
 *   `print(a, b)` a call of `internal.print` with an array.
 * - A var that the compiler made has OPA's form `__localN__`. A wildcard is `_`. A var that the compiler renamed in a
 *   nested scope (`x$3`) has its name in the source, as OPA's trace gives it from `LocalMetadata`.
 *
 * The traced evaluation evaluates the bodies in OPA's form (see [OpaRewrites]). Thus the other rewrites of OPA are in
 * the expressions already.
 *
 * ```rego
 * x := count(input.xs) > 1      # in a module: __local0__ = input.xs; count(__local0__, __local1__); gt(__local1__, 1)
 * ```
 */
@Rego4kVolatile class OpaText(private val module: Boolean) {
    fun body(body: Body): String = if (body.isEmpty()) "true" else body.joinToString("; ") { expr(it) }

    fun expr(e: Expr): String {
        val text = when (val kind = e.kind) {
            is TermExpr -> exprTerm(kind.term)
            is Not -> "not " + expr(kind.expr)
            is SomeDecl -> "some " + kind.vars.joinToString(", ") { term(it) }
            is SomeIn -> "some ${kind.key?.let { term(it) + ", " } ?: ""}${term(kind.value)} in ${term(kind.collection)}"
            is Every -> "every ${kind.key?.let { term(it) + ", " } ?: ""}${term(kind.value)} in ${term(kind.domain)} { ${body(kind.body)} }"
            is Block -> "{ ${body(kind.body)} }"
            is Logic.And -> "${expr(kind.left)} and ${expr(kind.right)}"
            is Logic.Or -> "${expr(kind.left)} or ${expr(kind.right)}"
        }
        return text + e.with.joinToString("") { " with ${term(it.target)} as ${term(it.value)}" }
    }

    /** The text of the term of an expression: a unification is infix, as OPA's `Expr.String` gives it. */
    private fun exprTerm(t: Term): String =
        if (t is Call && t.args.size == 2 && (t.opName == "eq" || t.opName == "assign" || (module && t.opName == "equal"))) {
            "${term(t.args[0])} = ${term(t.args[1])}"
        } else {
            term(t)
        }

    fun term(t: Term): String = when (t) {
        is Var -> varText(t.name, module)
        is Scalar -> RegoText.format(t.value)
        is Ref -> term(t.head) + t.path.joinToString("") { p ->
            val key = ((p as? Scalar)?.value as? Str)?.value
            if (key != null && IDENTIFIER.matches(key) && key !in KEYWORDS) ".$key" else "[${term(p)}]"
        }
        is Call -> if (t.opName == "print") "internal.print([${t.args.joinToString(", ") { term(it) }}])" else term(t.op) + t.args.joinToString(", ", "(", ")") { term(it) }
        is ArrayTerm -> t.items.joinToString(", ", "[", "]") { term(it) }
        is SetTerm -> if (t.items.isEmpty()) "set()" else t.items.joinToString(", ", "{", "}") { term(it) }
        is ObjectTerm -> t.entries.joinToString(", ", "{", "}") { (k, v) -> "${term(k)}: ${term(v)}" }
        is ArrayCompr -> "[${term(t.head)} | ${body(t.body)}]"
        is SetCompr -> "{${term(t.head)} | ${body(t.body)}}"
        is ObjectCompr -> "{${term(t.key)}: ${term(t.value)} | ${body(t.body)}}"
        is TemplateString -> "\$\"" + t.parts.joinToString("") { p -> if (p is String) p else "{${if (p is Term) term(p) else expr(p as Expr)}}" } + "\""
    }

    companion object {
        /** The path of the rules of [rule], as OPA's trace gives it: the constant prefix of the ref of its head. */
        fun rulePath(rule: Rule): String {
            val ref = rule.head.ref
            return OpaText(module = true).term(Ref(ref.head, ref.path.takeWhile { it is Scalar }))
        }

        /**
         * The text of the var [name] in a [module] or in the query. OPA's compiler gives each var of a nested scope and
         * each var that it makes the name `__localN__`, or `__localqN__` in the query. The trace gives a var of the source
         * its name in the source again, and keeps the others. The rewrites of the trace (see [OpaRewrites]) number
         * their vars from 1000000, so that they have other names than the vars of the compiler.
         */
        fun varText(name: String, module: Boolean): String {
            val prefix = if (module) "__local" else "__localq"
            return when {
                name == "_" || name.startsWith("\$_") -> "_"
                name.startsWith("\$opa") -> prefix + (name.removePrefix("\$opa").toInt() + 1_000_000) + "__"
                name.startsWith("$") -> prefix + name.filter(Char::isDigit).ifEmpty { "0" } + "__"
                else -> name.substringBefore('$')
            }
        }

        private val IDENTIFIER = Regex("[a-zA-Z_][a-zA-Z0-9_]*")

        /** The keywords of Rego v1. OPA's text of a ref puts a key that is a keyword in brackets. */
        private val KEYWORDS = setOf("as", "contains", "default", "else", "every", "false", "if", "import", "in", "not", "null", "package", "some", "true", "with")
    }
}

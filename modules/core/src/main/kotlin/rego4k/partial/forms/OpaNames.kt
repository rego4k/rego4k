package rego4k.partial.forms

import rego4k.ast.Body
import rego4k.ast.Expr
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
import rego4k.ast.terms.SetCompr
import rego4k.ast.terms.SetTerm
import rego4k.ast.terms.TemplateString
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var

/**
 * The names of the vars of OPA's compiler, for the bodies of one compile. OPA's compiler gives each var that it makes,
 * each var that `:=`, `some` or `every` declares, and each arg of a function the name `__localN__` in a module or
 * `__localqN__` in a query. A wildcard is `$N`. Another var keeps its name, also in a closure. The compiler of rego4k
 * keeps a var of the top level of a body with its name, gives a var of a closure the suffix `$N` (`x$3`), and gives the
 * vars that it makes a name that starts with `$`. Thus the partial evaluator renames them, so that a residual query has
 * OPA's vars, and the vars of the query that are not OPA's generated vars stay in the result (see `copypropagation`).
 * A new name is not one of the [used] names of the source, as in OPA's `localVarGenerator`.
 */
class OpaNames(private val prefix: String, private val used: Set<String>) {
    private var next = 0

    /** The next name that the source does not use. */
    private fun next(): String = generateSequence { "$prefix${next++}__" }.first { it !in used }

    /** The renames of the vars of one rule and its `else` branches, or of one query. */
    inner class Renames(private val declared: Set<String>, private val args: Set<String>) {
        private val names = HashMap<String, String>()

        fun name(v: String): String = when {
            v == "input" || v == "data" -> v
            v in args -> names.getOrPut(v) { next() }
            v.startsWith("\$_") && v.drop(2).all(Char::isDigit) -> "$" + v.drop(2)
            v in declared -> names.getOrPut(v) { next() }
            CLOSURE_VAR.matches(v) -> v.substringBefore('$')
            v.contains('$') -> names.getOrPut(v) { next() }
            else -> v
        }

        /** A new var of the compiler, for example the key of `every` without a key. */
        fun fresh(): Var = Var(next())

        /**
         * Gives the vars of the query [body] their names in the order of the stages of OPA's compiler: first the
         * declared vars, then the other vars of the compiler, and last the vars of `rewriteDynamics`. The copy
         * propagation sorts the vars by name, so this order decides which bindings stay. [vars] are the vars of the body
         * after the rewrites, and [keys] are the keys that the rewrites made for `some x in xs`.
         */
        fun reserve(body: Body, keys: List<Var>, vars: Collection<Var>) {
            val key = keys.iterator()
            declarations(body).forEach { v -> if (v != null) name(v) else if (key.hasNext()) name(key.next().name) }
            vars.filter { !it.name.startsWith("\$opa") }.forEach { name(it.name) }
        }
    }

    /** The renames for the [bodies] of one rule and its `else` branches, or of one query, and the [args] of a function. */
    fun renames(bodies: List<Body>, args: List<Term>): Renames =
        Renames(bodies.flatMap(::declarations).filterNotNull().toSet(), args.flatMap(::varNames).toSet())

    private companion object {
        /** A var of a closure that the compiler of rego4k renamed: `x$3` is the var `x` of OPA. */
        val CLOSURE_VAR = Regex("""^[A-Za-z_][A-Za-z0-9_]*\$\d+$""")

        /**
         * The vars that [body] declares, also in its closures, in the order of OPA's `rewriteLocalVars`. A null is the
         * key that OPA makes for `some x in xs`. The closures of the value of `:=` come before the vars that it declares.
         */
        fun declarations(body: Body): List<String?> = body.flatMap(::declarations)

        private fun declarations(e: Expr): List<String?> {
            val withs = e.with.flatMap { closures(it.value) }
            return when (val k = e.kind) {
                is SomeDecl -> k.vars.map { it.name }
                is SomeIn -> (if (k.key == null) listOf(null) else emptyList()) + listOfNotNull(k.key, k.value).flatMap(::varNames).sorted() + closures(k.collection) + withs
                is Every -> closures(k.domain) + listOfNotNull(k.key, k.value).flatMap(::varNames) + declarations(k.body) + withs
                is Not -> declarations(k.expr) + withs
                is Block -> declarations(k.body) + withs
                is Logic -> declarations(k.left) + declarations(k.right) + withs
                is TermExpr -> {
                    val t = k.term
                    if (t is Call && t.opName == "assign") closures(t.args[1]) + withs + varNames(t.args[0]) else closures(t) + withs
                }
            }
        }

        /** The [declarations] of the closures of [t]. */
        private fun closures(t: Term): List<String?> = when (t) {
            is ArrayCompr -> declarations(t.body)
            is SetCompr -> declarations(t.body)
            is ObjectCompr -> declarations(t.body)
            is TemplateString -> t.parts.flatMap { if (it is Expr) declarations(it) else if (it is Term) closures(it) else emptyList() }
            is Call -> t.args.flatMap(::closures)
            is Ref -> closures(t.head) + t.path.flatMap(::closures)
            is ArrayTerm -> t.items.flatMap(::closures)
            is SetTerm -> t.items.flatMap(::closures)
            is ObjectTerm -> t.entries.flatMap { (k, v) -> closures(k) + closures(v) }
            else -> emptyList()
        }

        /** The vars that the pattern [t] declares. */
        fun varNames(t: Term): List<String> = when (t) {
            is Var -> listOf(t.name)
            is ArrayTerm -> t.items.flatMap(::varNames)
            is ObjectTerm -> t.entries.flatMap { varNames(it.second) }
            else -> emptyList()
        }
    }
}

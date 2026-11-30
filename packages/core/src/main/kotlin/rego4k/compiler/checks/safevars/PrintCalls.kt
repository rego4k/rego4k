package rego4k.compiler.checks.safevars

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
import rego4k.ast.terms.*
import rego4k.errors.RegoException

/**
 * OPA's check of the arguments of `print` (`rewritePrintCalls`). Each var of an argument must be bound by an expression
 * before the call, in the order of the source, or be declared before the call, or be a parameter of the function.
 * Else the error is "var x is undeclared". The check examines a rule or a query after [Expansion], which puts each
 * argument of `print` into a set comprehension, as OPA does.
 *
 * As in OPA, the check first examines the closures of a body, and then the calls of `print` in the body. It stops at the
 * first error. [arity] gives the number of args of a function by its full name, or null for an unknown function.
 */
internal class PrintCalls(private val arity: (String) -> Int?) {

    /** The errors of an expanded branch of a rule: the vars of its parameters are declared. */
    fun check(rule: Rule.Defined): List<RegoException> =
        check(rule.body, UnsafeVars.RESERVED + mutableSetOf<String>().also { s -> rule.head.args?.forEach { allVars(it, s) } })

    /** The errors of an expanded query. */
    fun check(query: Body): List<RegoException> = check(query, UnsafeVars.RESERVED)

    private fun check(body: Body, globals: Set<String>): List<RegoException> {
        for ((i, e) in body.withIndex()) {
            val safe = outputs(body.subList(0, i), globals)
            closures(e, safe).firstNotNullOfOrNull { (closure, bound) -> check(closure, bound).ifEmpty { null } }?.let { return it }
        }
        for ((i, e) in body.withIndex()) {
            val call = (e.kind as? TermExpr)?.term as? Call ?: continue
            if (call.opName != "print") continue
            val safe = outputs(body.subList(0, i), globals)
            // Each argument is a set comprehension, and its body has the vars of the argument.
            val errors = call.args.flatMap { arg ->
                val vars = (arg as SetCompr).body.fold(mutableSetOf<String>()) { s, x -> safetyVars(x, s) }
                (vars - safe).filterNot(::isDeclared).sorted()
                    .map { RegoException(RegoException.COMPILE, "var ${displayName(it)} is undeclared", e.location) }
            }
            if (errors.isNotEmpty()) return errors
        }
        return emptyList()
    }

    /** The [globals] and the vars that the expressions of [body] bind (`outputVarsForBody` in OPA). */
    private fun outputs(body: Body, globals: Set<String>): Set<String> =
        body.fold(globals) { safe, e -> safe + outputVars(e, safe, arity) }

    /** The closures of [e] that are not in another closure, each with the vars that are safe in it. */
    private fun closures(e: Expr, safe: Set<String>): List<Pair<Body, Set<String>>> {
        val out = mutableListOf<Pair<Body, Set<String>>>()
        fun term(t: Term) {
            when (t) {
                is ArrayCompr -> out += t.body to safe
                is SetCompr -> out += t.body to safe
                is ObjectCompr -> out += t.body to safe
                is Ref -> { term(t.head); t.path.forEach(::term) }
                is ArrayTerm -> t.items.forEach(::term)
                is SetTerm -> t.items.forEach(::term)
                is ObjectTerm -> t.entries.forEach { term(it.first); term(it.second) }
                is Call -> t.args.forEach(::term)
                is Var, is Scalar, is TemplateString -> {}
            }
        }
        when (val k = e.kind) {
            is TermExpr -> term(k.term)
            is Every -> out += k.body to safe
            is Not -> (k.expr.kind as? Block)?.let { out += it.body to safe } ?: run { out += closures(k.expr, safe) }
            is Block -> out += k.body to safe
            is Logic -> listOf(k.left, k.right).forEach { op -> out += ((op.kind as? Block)?.body ?: listOf(op)) to safe }
            is SomeIn, is SomeDecl -> {}
        }
        e.with.forEach { term(it.value) }
        return out
    }

    /**
     * True if [name] is declared. OPA gives each declared var and each var of the compiler a generated name, and these
     * names are safe. In [Expansion], these names have a `$`: a var gets its unique name only after its declaration.
     */
    private fun isDeclared(name: String) = '$' in name && !isWildcard(name)
}

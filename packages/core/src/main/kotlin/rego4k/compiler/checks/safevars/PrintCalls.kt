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
        check(rule.body, (UnsafeVars.RESERVED + mutableSetOf<String>().also { s -> rule.head.args?.forEach { allVars(it, s) } })::contains)

    /** The errors of an expanded query. */
    fun check(query: Body): List<RegoException> = check(query, UnsafeVars.RESERVED::contains)

    /**
     * The errors of [body], where the vars for which [isGlobal] is true are safe. Each expression sees these vars and the
     * vars that the expressions before it bind (`outputVarsForBody` in OPA). The check adds the bound vars to one set,
     * expression by expression, and does not copy the global vars. Thus its time grows linearly with the length of the body.
     */
    private fun check(body: Body, isGlobal: (String) -> Boolean): List<RegoException> {
        val boundForClosures = mutableSetOf<String>()
        val safeInClosures = { v: String -> v in boundForClosures || isGlobal(v) }
        for (e in body) {
            closures(e).firstNotNullOfOrNull { closure -> check(closure, safeInClosures).ifEmpty { null } }?.let { return it }
            boundForClosures += outputVars(e, safeInClosures, arity)
        }
        val bound = mutableSetOf<String>()
        val safe = { v: String -> v in bound || isGlobal(v) }
        for (e in body) {
            val call = (e.kind as? TermExpr)?.term as? Call
            if (call?.opName == "print") {
                // Each argument is a set comprehension, and its body has the vars of the argument.
                val errors = call.args.flatMap { arg ->
                    val vars = (arg as SetCompr).body.fold(mutableSetOf<String>()) { s, x -> safetyVars(x, s) }
                    vars.filter { !safe(it) && !isDeclared(it) }.sorted()
                        .map { RegoException(RegoException.COMPILE, "var ${displayName(it)} is undeclared", arg.location ?: e.location) }
                }
                if (errors.isNotEmpty()) return errors
            }
            bound += outputVars(e, safe, arity)
        }
        return emptyList()
    }

    /** The closures of [e] that are not in another closure. */
    private fun closures(e: Expr): List<Body> {
        val out = mutableListOf<Body>()
        fun term(t: Term) {
            when (t) {
                is ArrayCompr -> out += t.body
                is SetCompr -> out += t.body
                is ObjectCompr -> out += t.body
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
            is Every -> out += k.body
            is Not -> (k.expr.kind as? Block)?.let { out += it.body } ?: run { out += closures(k.expr) }
            is Block -> out += k.body
            is Logic -> listOf(k.left, k.right).forEach { op -> out += (op.kind as? Block)?.body ?: listOf(op) }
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

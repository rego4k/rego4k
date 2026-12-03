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
import rego4k.trampolines.Trampoline
import rego4k.trampolines.checkpoint
import rego4k.ast.traversals.walk
import rego4k.errors.RegoException
import rego4k.ast.traversals.or
import rego4k.optins.Rego4kVolatile
import rego4k.compiler.checks.safevars.vars.allVars
import rego4k.compiler.checks.safevars.vars.outputVars
import rego4k.compiler.checks.safevars.vars.safetyVars

/**
 * OPA's check of the arguments of `print` (`rewritePrintCalls`). Each var of an argument must be bound by an expression
 * before the call, in the order of the source, or be declared before the call, or be a parameter of the function.
 * Else the error is "var x is undeclared". The check examines a rule or a query after [Expansion], which puts each
 * argument of `print` into a set comprehension, as OPA does.
 *
 * As in OPA, the check first examines the closures of a body, and then the calls of `print` in the body. It stops at the
 * first error. [arity] gives the number of args of a function by its full name, or null for an unknown function.
 *
 * The key and the value of `every` are safe in its body. OPA examines the closures of the head of a rule and of the
 * domain of `every` apart from the body around them: only the globals are safe there (see [Moves.detached]).
 *
 * OPA checks `print` before it moves the nested calls, the `with` values and the heads of refs into expressions of
 * their own. Thus the expressions that [Expansion] moved out of an expression ([Moves.moved]) do not bind vars for the
 * closures of that expression. An expression that computes a term of [Moves.held] binds no vars if another of its
 * vars is unsafe.
 */
@Rego4kVolatile class PrintCalls(private val arity: (String) -> Int?, private val moves: Moves) {

    /** The errors of an expanded branch of a rule: the vars of its parameters are declared. */
    fun check(rule: Rule.Defined): List<RegoException> {
        val globals = UnsafeVars.RESERVED + mutableSetOf<String>().also { s -> rule.head.args?.forEach { allVars(it, s) } }
        return Trampoline.run { check(rule.body, globals::contains, globals::contains) }
    }

    /** The errors of an expanded query. */
    fun check(query: Body): List<RegoException> = Trampoline.run { check(query, UnsafeVars.RESERVED::contains, UnsafeVars.RESERVED::contains) }

    /**
     * The errors of [body], where the vars for which [isSafe] is true are safe. Each expression sees these vars and the
     * vars that the expressions before it bind (`outputVarsForBody` in OPA, see [Bindings]). The check adds the bound vars
     * to one set, and does not copy the safe vars. Thus its time grows linearly with the length of the body.
     * [isGlobal] is true for the globals of the rule or the query. The function does a checkpoint of the trampoline, so
     * closures nested 10000 levels deep do not overflow the stack.
     */
    private suspend fun check(body: Body, isSafe: (String) -> Boolean, isGlobal: (String) -> Boolean): List<RegoException> {
        checkpoint()
        val inClosures = Bindings(isSafe)
        for (e in body) {
            val safeAround = if (e in moves.detached) isGlobal else inClosures.isBound
            closures(e).firstNotNullOfOrNull { (closure, declared) ->
                check(closure, safeAround.or { it in declared }, isGlobal).ifEmpty { null }
            }?.let { return it }
            inClosures.add(e)
        }
        val bindings = Bindings(isSafe)
        val safe = bindings.isBound
        // The vars of the expressions before the call of `print`. The check collects them only for a call of `print`, so
        // that it does not walk the nested bodies of a body without such a call again for each body around it.
        val before = mutableSetOf<String>()
        var collected = 0
        for ((i, e) in body.withIndex()) {
            val call = (e.kind as? TermExpr)?.term as? Call
            if (call?.opName == "print") {
                while (collected < i) allVars(body[collected++], before)
                // Each argument is a set comprehension, and its body has the vars of the argument.
                val errors = call.args.flatMap { arg ->
                    val vars = (arg as SetCompr).body.fold(mutableSetOf<String>()) { s, x -> safetyVars(x, s) }
                    vars.filter { !safe(it) && !isNew(it) && !(isGenerated(it) && it in before) }.sorted()
                        .map { RegoException(RegoException.COMPILE, "var ${displayName(it)} is undeclared", arg.location ?: e.location) }
                }
                if (errors.isNotEmpty()) return errors
            }
            bindings.add(e)
        }
        return emptyList()
    }

    /**
     * The vars that the expressions of a body bind, as OPA sees them before it moves terms into expressions of their own.
     * [add] adds the expressions in their order. An expression of [Moves.moved] is a part of the next expression that is
     * not moved: together they bind their vars only after that expression. A `not` binds no vars, also with its moved
     * expressions.
     */
    private inner class Bindings(isSafe: (String) -> Boolean) {
        private val bound = mutableSetOf<String>()
        private val boundByMoved = mutableSetOf<String>()

        /** True for a var that is safe, or that an expression before the current expression binds. */
        val isBound = isSafe.or { it in bound }

        fun add(e: Expr) {
            boundByMoved += outputs(e, isBound.or { it in boundByMoved })
            if (e in moves.moved) return
            if (e.kind !is Not) bound += boundByMoved
            boundByMoved.clear()
        }

        /** The vars that [e] binds (see [outputVars]). An expression with an unsafe var of [Moves.held] and another unsafe var binds none. */
        private fun outputs(e: Expr, isSafe: (String) -> Boolean): Set<String> {
            val outputs = outputVars(e, isSafe, arity)
            // Only an expression that binds vars needs the walk of its safety vars. Thus a chain of `and` is not walked at each level.
            if (outputs.isEmpty()) return outputs
            val unsafe = safetyVars(e).filterNot(isSafe)
            return if (unsafe.size > 1 && unsafe.any { it in moves.held }) emptySet() else outputs
        }
    }

    /** The closures of [e] that are not in another closure, each with the vars that it declares: the key and the value of `every`. */
    private fun closures(e: Expr): List<Pair<Body, Set<String>>> {
        val out = mutableListOf<Pair<Body, Set<String>>>()
        fun term(t: Term) = walk(t) { part ->
            when (part) {
                is ArrayCompr -> { out += part.body to emptySet(); emptyList() }
                is SetCompr -> { out += part.body to emptySet(); emptyList() }
                is ObjectCompr -> { out += part.body to emptySet(); emptyList() }
                is Ref -> listOf(part.head) + part.path
                is ArrayTerm -> part.items
                is SetTerm -> part.items
                is ObjectTerm -> part.entries.flatMap { it.toList() }
                is Call -> part.args
                is Var, is Scalar, is TemplateString -> emptyList()
            }
        }
        when (val k = e.kind) {
            is TermExpr -> term(k.term)
            is Every -> out += k.body to listOfNotNull(k.key, k.value).flatMapTo(mutableSetOf()) { allVars(it) }
            is Not -> (k.expr.kind as? Block)?.let { out += it.body to emptySet() } ?: run { out += closures(k.expr) }
            is Block -> out += k.body to emptySet()
            is Logic -> listOf(k.left, k.right).forEach { op -> out += ((op.kind as? Block)?.body ?: listOf(op)) to emptySet() }
            is SomeIn, is SomeDecl -> {}
        }
        e.with.forEach { term(it.value) }
        return out
    }

    /**
     * True if [name] is a generated name. OPA gives each declared var and each var of the compiler a generated name. Such
     * a var is safe in `print` if an expression before the call in the same body has it (OPA's fix of its issue 7647).
     * In [Expansion], these names have a `$`: a var gets its unique name only after its declaration.
     */
    private fun isGenerated(name: String) = '$' in name && !isWildcard(name)

    /** True if [Expansion] made the var [name] for a term of the argument, for example `$e0` in `{$e0 | $e0 = x}`. */
    private fun isNew(name: String) = name.startsWith('$') && !isWildcard(name)
}

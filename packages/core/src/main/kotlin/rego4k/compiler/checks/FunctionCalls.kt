package rego4k.compiler.checks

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
import rego4k.ast.sources.Location
import rego4k.ast.terms.*
import rego4k.compiler.typecheck.errors.argException
import rego4k.compiler.typecheck.errors.params
import rego4k.errors.RegoException
import rego4k.types.FunctionType
import rego4k.types.Type

/**
 * The type errors for calls of unknown functions and for calls with the wrong number of arguments (`checkUndefinedFuncs`
 * in OPA). A call that is an expression can have one more argument, the output. A call in a term cannot have it, because
 * the term is its output.
 *
 * [globals] are the names of the rules and the imports of the module. [arity] gives the number of args of a function by its full name.
 * [builtins] gives the types of the builtins, for the message of a builtin.
 */
internal class FunctionCalls(
    private val globals: Map<String, Ref>,
    private val arity: (String) -> Int?,
    private val builtins: Map<String, FunctionType>,
) {
    /**
     * The errors of [rule] and its `else` branches. OPA moves each call of a head into the body before this check. Thus a
     * call in a head is a call in a term.
     */
    fun check(rule: Rule): List<RegoException> = generateSequence(rule) { (it as? Rule.Defined)?.elseRule }.flatMap { r ->
        (r.head.ref.path + r.head.args.orEmpty() + listOfNotNull(r.head.key, r.head.value)).flatMap { terms(it, null, r.location) } +
            (r as? Rule.Defined)?.body.orEmpty().flatMap { checkExpr(it) }
    }.toList()

    /** The errors of a query. */
    fun check(query: Body): List<RegoException> = query.flatMap { checkExpr(it) }

    /** The errors of an expression. It is deep-recursive, so a chain of 10000 `and` or nested `not { }` does not overflow the stack. */
    private val checkExpr = DeepRecursiveFunction<Expr, List<RegoException>> { e ->
        val top = (e.kind as? TermExpr)?.term as? Call
        val term = { t: Term -> terms(t, top, e.location) }
        val errors = when (val k = e.kind) {
            is TermExpr -> term(k.term)
            is SomeIn -> listOfNotNull(k.key, k.value, k.collection).flatMap(term)
            is Every -> term(k.domain) + k.body.flatMap { callRecursive(it) }
            is Block -> k.body.flatMap { callRecursive(it) }
            is Logic -> callRecursive(k.left) + callRecursive(k.right)
            is Not -> callRecursive(k.expr)
            is SomeDecl -> emptyList()
        }
        errors + e.with.flatMap { term(it.value) }
    }

    /** The errors of the calls in [t]. [top] is the call of the expression, if it has one. [location] is the location of the expression. */
    private fun terms(t: Term, top: Call?, location: Location?): List<RegoException> {
        val errors = mutableListOf<RegoException>()
        // Deep-recursive, so a deep term, for example a chain of 10000 operators, does not overflow the stack.
        val term = DeepRecursiveFunction<Term, Unit> { t ->
            when (t) {
                is Call -> { check(t, t === top, location)?.let { errors += it }; t.args.forEach { callRecursive(it) } }
                is Ref -> { callRecursive(t.head); t.path.forEach { callRecursive(it) } }
                is ArrayTerm -> t.items.forEach { callRecursive(it) }
                is SetTerm -> t.items.forEach { callRecursive(it) }
                is ObjectTerm -> t.entries.forEach { (k, v) -> callRecursive(k); callRecursive(v) }
                is ArrayCompr -> { callRecursive(t.head); t.body.forEach { errors += checkExpr.callRecursive(it) } }
                is SetCompr -> { callRecursive(t.head); t.body.forEach { errors += checkExpr.callRecursive(it) } }
                is ObjectCompr -> { callRecursive(t.key); callRecursive(t.value); t.body.forEach { errors += checkExpr.callRecursive(it) } }
                is TemplateString -> t.parts.forEach { if (it is Term) callRecursive(it); if (it is Expr) errors += checkExpr.callRecursive(it) }
                is Var, is Scalar -> {}
            }
        }
        term(t)
        return errors
    }

    /**
     * The error of [call], if it calls an unknown function or has the wrong number of arguments.
     * [expression] is true if the call is an expression.
     */
    private fun check(call: Call, expression: Boolean, location: Location?): RegoException? {
        val op = globals[call.op.headVar?.name]?.let { Ref(it.head, it.path + call.op.path) } ?: call.op
        val name = refToName(op)
        val at = call.location ?: location
        if (name == "eq" || name == "assign") return null
        val n = arity(name) ?: return RegoException(RegoException.TYPE, "undefined function ${op.text()}", at)
        val count = call.args.size
        if (n < 0 || count == n || (expression && count == n + 1)) return null
        val type = builtins[name]
            ?: return RegoException(RegoException.TYPE, "function $name has arity $n, got $count argument${if (count == 1) "" else "s"}", at)
        // A call in a term has an output var after OPA's rewrite. The message shows it as an unknown type.
        val have = call.args.map { (it as? Scalar)?.let { s -> Type.of(s.value) } } + if (expression) emptyList() else listOf(null)
        return argException(at, name, "arity mismatch", have, params(type, withResult = false))
    }
}

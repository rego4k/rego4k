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
import rego4k.errors.RegoException
import rego4k.types.FunctionType
import rego4k.types.Type

/**
 * The type errors for calls with the wrong number of arguments (`checkUndefinedFuncs` in OPA). A call that is an expression
 * can have one more argument, the output. A call in a term cannot have it, because the term is its output.
 *
 * [globals] are the names of the rules and the imports of the module. [arity] gives the number of args of a function by its full name.
 * [builtins] gives the types of the builtins, for the message of a builtin.
 */
internal class FunctionCalls(
    private val globals: Map<String, Ref>,
    private val arity: (String) -> Int?,
    private val builtins: Map<String, FunctionType>,
) {
    /** The errors of the bodies of [rule] and its `else` branches. */
    fun check(rule: Rule): List<RegoException> =
        generateSequence(rule) { (it as? Rule.Defined)?.elseRule }.flatMap { (it as? Rule.Defined)?.body.orEmpty() }.flatMap(::check).toList()

    /** The errors of a query. */
    fun check(query: Body): List<RegoException> = query.flatMap(::check)

    private fun check(e: Expr): List<RegoException> {
        val top = (e.kind as? TermExpr)?.term as? Call
        val errors = mutableListOf<RegoException>()
        // Deep-recursive, so a deep term, for example a chain of 10000 operators, does not overflow the stack.
        val term = DeepRecursiveFunction<Term, Unit> { t ->
            when (t) {
                is Call -> { check(t, t === top, e.location)?.let { errors += it }; t.args.forEach { callRecursive(it) } }
                is Ref -> { callRecursive(t.head); t.path.forEach { callRecursive(it) } }
                is ArrayTerm -> t.items.forEach { callRecursive(it) }
                is SetTerm -> t.items.forEach { callRecursive(it) }
                is ObjectTerm -> t.entries.forEach { (k, v) -> callRecursive(k); callRecursive(v) }
                is ArrayCompr -> { callRecursive(t.head); t.body.forEach { errors += check(it) } }
                is SetCompr -> { callRecursive(t.head); t.body.forEach { errors += check(it) } }
                is ObjectCompr -> { callRecursive(t.key); callRecursive(t.value); t.body.forEach { errors += check(it) } }
                is TemplateString -> t.parts.forEach { if (it is Term) callRecursive(it); if (it is Expr) errors += check(it) }
                is Var, is Scalar -> {}
            }
        }
        when (val k = e.kind) {
            is TermExpr -> term(k.term)
            is SomeIn -> listOfNotNull(k.key, k.value, k.collection).forEach { term(it) }
            is Every -> { term(k.domain); k.body.forEach { errors += check(it) } }
            is Block -> k.body.forEach { errors += check(it) }
            is Logic -> { errors += check(k.left); errors += check(k.right) }
            is Not -> errors += check(k.expr)
            is SomeDecl -> {}
        }
        e.with.forEach { term(it.value) }
        return errors
    }

    /** The error of [call], if it has the wrong number of arguments. [expression] is true if the call is an expression. */
    private fun check(call: Call, expression: Boolean, location: Location?): RegoException? {
        val name = globals[call.op.headVar?.name]?.let { refToName(Ref(it.head, it.path + call.op.path)) } ?: refToName(call.op)
        val n = arity(name)?.takeIf { it >= 0 } ?: return null
        val count = call.args.size
        if (count == n || (expression && count == n + 1)) return null
        val at = call.location ?: location
        val type = builtins[name]
            ?: return RegoException(RegoException.TYPE, "function $name has arity $n, got $count argument${if (count == 1) "" else "s"}", at)
        // A call in a term has an output var after OPA's rewrite. The message shows it as an unknown type.
        val have = call.args.map { (it as? Scalar)?.let { s -> Type.of(s.value).toString() } ?: "???" } + if (expression) emptyList() else listOf("???")
        return RegoException(RegoException.TYPE, "$name: arity mismatch", at, "\thave: (${have.joinToString(", ")})\n\twant: (${type.args.joinToString(", ")})")
    }
}

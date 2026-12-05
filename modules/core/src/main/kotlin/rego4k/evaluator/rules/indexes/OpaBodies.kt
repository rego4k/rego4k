package rego4k.evaluator.rules.indexes

import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.exprkinds.*
import rego4k.ast.terms.*
import rego4k.ast.traversals.compareTerms
import rego4k.ast.traversals.isRootDocument
import java.util.IdentityHashMap
import rego4k.optins.Rego4kVolatile

/**
 * The [body] of a rule as OPA's compiler gives it to the rule index. The compiler of rego4k already moves the calls,
 * the value of the head and the domain of `every` into expressions of their own, as OPA does. These rewrites of OPA
 * remain:
 * 1. `some x in xs` becomes `x = xs[k]`, and `some x` goes away (`rewriteSomeDeclStatement`).
 * 2. `:=` becomes `=`. In a module, `==` with two operands becomes `=` too (`rewriteEquals`).
 * 3. A ref whose head is a collection gets a local for its head: `[1, 2][i]` becomes `l = [1, 2]; l[i]`
 *    (`expandExprRef`).
 * 4. A ref or a comprehension in an operand of a call, in a collection or in the path of a ref moves into an expression
 *    of its own: `count(input.xs)` becomes `l = input.xs; count(l)` (`rewriteDynamics`). An operand of `=` that is a
 *    ref, and a ref alone, stay. `input` and `data` alone are refs too.
 *
 * Each new expression has the `with` modifiers of the expression that it comes from, and the location of its term.
 *
 * ```rego
 * some x in ["a", input.b]
 * # l1 = input.b; l0 = ["a", l1]; x = l0[k]
 * ```
 */
@Rego4kVolatile fun opaBody(body: Body): List<Expr> = OpaRewrites(module = true, nested = false).body(body)

/**
 * The rewrites of [opaBody], for the bodies of the rules of a [module] or for a query. If [nested] is true, the bodies
 * of comprehensions, of `every` and of `not { }` get the rewrites too, as in OPA. The index does not need them.
 *
 * Each new local has a new name, also in the next bodies that the same rewrites rewrite. The rewrites keep the result
 * of each body, so a body that they rewrote does not change again. The trace uses them to evaluate a body in OPA's form
 * (see `rego4k.evaluator.tracers.TracingEvaluation`).
 */
@Rego4kVolatile class OpaRewrites(private val module: Boolean, private val nested: Boolean) {
    private var locals = 0

    /** The locals that the rewrites made for the keys of `some x in xs`, in the order of the rewrites. */
    val someInKeys = ArrayList<Var>()

    /** The result of each body that the rewrites rewrote, by the identity of the body. A result is its own result. */
    private val results = IdentityHashMap<Body, List<Expr>>()

    fun body(body: Body): List<Expr> = results[body] ?: body.flatMap { expr(it) }.also {
        results[body] = it
        results[it] = it
    }

    /** A new local. */
    fun local() = Var("\$opa${locals++}")

    /**
     * The expressions that OPA's compiler makes of an expression: the expressions that its rewrites move out, then the
     * expression. It is deep-recursive, so a chain of 10000 `and` does not overflow the stack.
     */
    private val expr = DeepRecursiveFunction<Expr, List<Expr>> { e ->
        val term = when (val k = e.kind) {
            is SomeDecl -> return@DeepRecursiveFunction emptyList()
            is SomeIn -> eq(k.value, iterated(k))
            is TermExpr -> templateOutput(equality(k.term))
            is Logic.And -> return@DeepRecursiveFunction listOf(e.copy(kind = Logic.And(operand(k.left), operand(k.right))))
            is Logic.Or -> return@DeepRecursiveFunction listOf(e.copy(kind = Logic.Or(operand(k.left), operand(k.right))))
            is Every -> return@DeepRecursiveFunction listOf(if (nested) e.copy(kind = k.copy(body = nestedBody(k.body))) else e)
            is Not -> {
                val call = (k.expr.kind as? TermExpr)?.term as? Call
                if (call != null) {
                    // Another call is in the `not` only if the module enables `not { }`. Then it stays, as in OPA.
                    val moved = mutableListOf<Expr>()
                    val args = call.args.map { if (it is Call && it.op == TEMPLATE_STRING) expand(it, moved, e) else it }
                    return@DeepRecursiveFunction moved.flatMap(::dynamics) + e.copy(kind = Not(k.expr.copy(kind = TermExpr(call.copy(args = args)))))
                }
                val block = k.expr.kind as? Block
                if (!nested || block == null) return@DeepRecursiveFunction listOf(e)
                return@DeepRecursiveFunction listOf(e.copy(kind = Not(k.expr.copy(kind = Block(nestedBody(block.body))))))
            }
            is Block -> return@DeepRecursiveFunction listOf(e)
        }
        val moved = mutableListOf<Expr>()
        val expanded = if (term is Call) term.copy(args = term.args.map { expand(it, moved, e) }) else expand(term, moved, e)
        (moved + e.copy(kind = TermExpr(expanded))).flatMap(::dynamics)
    }

    /** The nested [body], rewritten. The rewrites keep the result, as for [body]. */
    private suspend fun DeepRecursiveScope<Expr, List<Expr>>.nestedBody(body: Body): List<Expr> =
        results[body] ?: body.flatMap { callRecursive(it) }.also {
            results[body] = it
            results[it] = it
        }

    /**
     * The operand [e] of `and` or `or`, with its body rewritten. An operand that is not a block stays an expression, if
     * the rewrites make one expression of it. Thus the trace shows the braces of the source, as OPA does.
     */
    private suspend fun DeepRecursiveScope<Expr, List<Expr>>.operand(e: Expr): Expr {
        val block = e.kind as? Block
        val body = (block?.body ?: listOf(e)).flatMap { callRecursive(it) }
        return when {
            block == null && body.size == 1 -> body.single()
            // The braces of a block that the rewrites make are not in the source: OPA's operand is not explicit.
            block == null -> Expr(Block(body), generated = true)
            else -> e.copy(kind = Block(body))
        }
    }

    /** The ref that `some k, v in xs` iterates: `xs[k]`. Without a key, k is a new local. */
    private fun iterated(k: SomeIn): Ref {
        val key = k.key ?: local().also { someInKeys += it }
        val collection = k.collection
        return if (collection is Ref) collection.copy(path = collection.path + key) else Ref(collection, listOf(key), collection.location)
    }

    /** [t] with a call of `:=`, or in a module of `==` with two operands, made a call of `=`. */
    private fun equality(t: Term): Term =
        if (t is Call && (t.opName == "assign" || module && t.opName == "equal" && t.args.size == 2)) eq(t.args[0], t.args[1]) else t

    /**
     * [t] with a template string that the compiler of rego4k moved into a var as a call with the var as its output:
     * `$local0 = internal.template_string(["a"])` becomes `internal.template_string(["a"], $local0)`. OPA's compiler
     * makes the template string a call before it moves it. Only the partial evaluator makes such calls.
     */
    private fun templateOutput(t: Term): Term {
        val (output, template) = (t as? Call)?.takeIf { it.opName == "eq" && it.args.size == 2 }?.args ?: return t
        val moved = output is Var && output.name.startsWith("$") && !output.name.startsWith("\$_")
        return if (moved && template is Call && template.op == TEMPLATE_STRING) template.copy(args = template.args + output) else t
    }

    /**
     * [t] with each call and each ref with a collection as its head moved into a new expression in [moved]
     * (`expandExprTerm`). A call gets an output local. It is deep-recursive, so a deep term does not overflow the stack.
     * The new expressions come from the expression [origin].
     */
    private fun expand(t: Term, moved: MutableList<Expr>, origin: Expr): Term = DeepRecursiveFunction<Term, Term> { x ->
        when (x) {
            is Call -> local().also { out -> moved += Expr(TermExpr(x.copy(args = x.args.map { callRecursive(it) } + out)), origin.with, x.location ?: origin.location, generated = true) }
            is Ref -> {
                val head = callRecursive(x.head)
                val path = x.path.map { callRecursive(it) }
                if (head is Var || head is Scalar) x.copy(head = head, path = path) else Ref(move(head, moved, origin), path, x.location)
            }
            is ArrayTerm -> x.copy(items = x.items.map { callRecursive(it) })
            is SetTerm -> x.copy(items = x.items.map { callRecursive(it) })
            is ObjectTerm -> x.copy(entries = x.entries.map { (k, v) -> callRecursive(k) to callRecursive(v) })
            else -> x
        }
    }(t)

    /** The expressions of `rewriteDynamics` for [e], then [e]. */
    private fun dynamics(e: Expr): List<Expr> {
        val t = (e.kind as TermExpr).term
        val moved = mutableListOf<Expr>()
        val term = when {
            t is Call && t.opName == "eq" && t.args.size == 2 -> t.copy(args = t.args.map { inOperand(it, moved, e) })
            t is Call -> t.copy(args = t.args.map { dynamic(it, moved, e) })
            else -> inOperand(t, moved, e)
        }
        return moved + e.copy(kind = TermExpr(term))
    }

    /** An operand of `=`, or a term alone (`rewriteDynamicsInTerm`): a ref stays, but the refs of its path move. */
    private fun inOperand(t: Term, moved: MutableList<Expr>, origin: Expr): Term = when (t) {
        is Ref -> t.copy(path = t.path.map { dynamic(it, moved, origin) })
        is Var -> if (isRootDocument(t)) Ref(t, emptyList(), t.location) else dynamic(t, moved, origin)
        is ArrayCompr, is SetCompr, is ObjectCompr -> if (nested) comprehension(t) else t
        else -> dynamic(t, moved, origin)
    }

    /**
     * [t] with each ref and each comprehension in it moved into a new expression in [moved] (`rewriteDynamicsOne`). The
     * entries of an object and the items of a set move in the order of their keys. A set has each item one time, as in
     * OPA's AST. It is deep-recursive, so a deep term does not overflow the stack.
     */
    private fun dynamic(t: Term, moved: MutableList<Expr>, origin: Expr): Term = DeepRecursiveFunction<Term, Term> { x ->
        when (x) {
            is Ref -> move(x.copy(path = x.path.map { callRecursive(it) }), moved, origin)
            is Var -> if (isRootDocument(x)) move(Ref(x, emptyList(), x.location), moved, origin) else x
            is ArrayTerm -> x.copy(items = x.items.map { callRecursive(it) })
            is SetTerm -> x.copy(items = x.items.distinct().sortedWith(::compareTerms).map { callRecursive(it) })
            is ObjectTerm -> x.copy(entries = x.entries.sortedWith { a, b -> compareTerms(a.first, b.first) }
                .map { (k, v) -> callRecursive(k) to callRecursive(v) })
            is ArrayCompr, is SetCompr, is ObjectCompr -> move(if (nested) comprehension(x) else x, moved, origin)
            else -> x
        }
    }(t)

    /** The comprehension [t] with its body rewritten. */
    private fun comprehension(t: Term): Term = when (t) {
        is ArrayCompr -> t.copy(body = body(t.body))
        is SetCompr -> t.copy(body = body(t.body))
        is ObjectCompr -> t.copy(body = body(t.body))
        else -> t
    }

    /** A new local, and the expression `local = t` in [moved], with the `with` modifiers of [origin] and the location of [t]. */
    private fun move(t: Term, moved: MutableList<Expr>, origin: Expr): Var =
        local().also { moved += Expr(TermExpr(eq(it, t)), origin.with, t.location ?: origin.location, generated = true) }
}

private fun eq(a: Term, b: Term) = Call(Ref(Var("eq"), emptyList()), listOf(a, b))

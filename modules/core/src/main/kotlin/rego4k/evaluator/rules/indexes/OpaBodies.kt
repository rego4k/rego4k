package rego4k.evaluator.rules.indexes

import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.With
import rego4k.ast.exprkinds.*
import rego4k.ast.terms.*
import rego4k.ast.traversals.compareTerms
import rego4k.optins.Rego4kVolatile

/**
 * The [body] of a rule as OPA's compiler gives it to the rule index. The compiler of rego4k already moves the calls,
 * the value of the head and the domain of `every` into expressions of their own, as OPA does. These rewrites of OPA
 * remain:
 * 1. `some x in xs` becomes `x = xs[k]`, and `some x` goes away (`rewriteSomeDeclStatement`).
 * 2. `:=` becomes `=`, and `==` with two operands becomes `=` (`rewriteEquals`).
 * 3. A ref whose head is a collection gets a local for its head: `[1, 2][i]` becomes `l = [1, 2]; l[i]`
 *    (`expandExprRef`).
 * 4. A ref or a comprehension in an operand of a call, in a collection or in the path of a ref moves into an expression
 *    of its own: `count(input.xs)` becomes `l = input.xs; count(l)` (`rewriteDynamics`). An operand of `=` that is a
 *    ref, and a ref alone, stay. `input` and `data` alone are refs too.
 *
 * Each new expression has the `with` modifiers of the expression that it comes from.
 *
 * ```rego
 * some x in ["a", input.b]
 * # l1 = input.b; l0 = ["a", l1]; x = l0[k]
 * ```
 */
@Rego4kVolatile fun opaBody(body: Body): List<Expr> = OpaRewrites().body(body)

/** The rewrites of [opaBody]. Each new local has a new name. */
private class OpaRewrites {
    private var locals = 0

    fun body(body: Body): List<Expr> = body.flatMap { expr(it) }

    /**
     * The expressions that OPA's compiler makes of an expression: the expressions that its rewrites move out, then the
     * expression. It is deep-recursive, so a chain of 10000 `and` does not overflow the stack.
     */
    private val expr = DeepRecursiveFunction<Expr, List<Expr>> { e ->
        val term = when (val k = e.kind) {
            is SomeDecl -> return@DeepRecursiveFunction emptyList()
            is SomeIn -> eq(k.value, iterated(k))
            is TermExpr -> equality(k.term)
            is Logic.And -> return@DeepRecursiveFunction listOf(e.copy(kind = Logic.And(operand(k.left), operand(k.right))))
            is Logic.Or -> return@DeepRecursiveFunction listOf(e.copy(kind = Logic.Or(operand(k.left), operand(k.right))))
            else -> return@DeepRecursiveFunction listOf(e)
        }
        val moved = mutableListOf<Expr>()
        val expanded = if (term is Call) term.copy(args = term.args.map { expand(it, moved, e.with) }) else expand(term, moved, e.with)
        (moved + e.copy(kind = TermExpr(expanded))).flatMap(::dynamics)
    }

    /** The operand [e] of `and` or `or`, with its body rewritten. */
    private suspend fun DeepRecursiveScope<Expr, List<Expr>>.operand(e: Expr) =
        Expr(Block(((e.kind as? Block)?.body ?: listOf(e)).flatMap { callRecursive(it) }))

    /** The ref that `some k, v in xs` iterates: `xs[k]`. Without a key, k is a new local. */
    private fun iterated(k: SomeIn): Ref {
        val key = k.key ?: local()
        val collection = k.collection
        return if (collection is Ref) collection.copy(path = collection.path + key) else Ref(collection, listOf(key))
    }

    /** [t] with a call of `:=`, or of `==` with two operands, made a call of `=`. */
    private fun equality(t: Term): Term =
        if (t is Call && (t.opName == "assign" || t.opName == "equal" && t.args.size == 2)) eq(t.args[0], t.args[1]) else t

    /**
     * [t] with each call and each ref with a collection as its head moved into a new expression in [moved]
     * (`expandExprTerm`). A call gets an output local. It is deep-recursive, so a deep term does not overflow the stack.
     */
    private fun expand(t: Term, moved: MutableList<Expr>, with: List<With>): Term = DeepRecursiveFunction<Term, Term> { x ->
        when (x) {
            is Call -> local().also { out -> moved += Expr(TermExpr(x.copy(args = x.args.map { callRecursive(it) } + out)), with) }
            is Ref -> {
                val head = callRecursive(x.head)
                val path = x.path.map { callRecursive(it) }
                if (head is Var || head is Scalar) x.copy(head = head, path = path) else Ref(move(head, moved, with), path)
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
            t is Call && t.opName == "eq" && t.args.size == 2 -> t.copy(args = t.args.map { inOperand(it, moved, e.with) })
            t is Call -> t.copy(args = t.args.map { dynamic(it, moved, e.with) })
            else -> inOperand(t, moved, e.with)
        }
        return moved + e.copy(kind = TermExpr(term))
    }

    /** An operand of `=`, or a term alone (`rewriteDynamicsInTerm`): a ref stays, but the refs of its path move. */
    private fun inOperand(t: Term, moved: MutableList<Expr>, with: List<With>): Term = when {
        t is Ref -> t.copy(path = t.path.map { dynamic(it, moved, with) })
        t is Var && isRoot(t) -> Ref(t, emptyList())
        t is ArrayCompr || t is SetCompr || t is ObjectCompr -> t
        else -> dynamic(t, moved, with)
    }

    /**
     * [t] with each ref and each comprehension in it moved into a new expression in [moved] (`rewriteDynamicsOne`). The
     * entries of an object and the items of a set move in the order of their keys. It is deep-recursive, so a deep term
     * does not overflow the stack.
     */
    private fun dynamic(t: Term, moved: MutableList<Expr>, with: List<With>): Term = DeepRecursiveFunction<Term, Term> { x ->
        when (x) {
            is Ref -> move(x.copy(path = x.path.map { callRecursive(it) }), moved, with)
            is Var -> if (isRoot(x)) move(Ref(x, emptyList()), moved, with) else x
            is ArrayTerm -> x.copy(items = x.items.map { callRecursive(it) })
            is SetTerm -> x.copy(items = x.items.sortedWith(::compareTerms).map { callRecursive(it) })
            is ObjectTerm -> x.copy(entries = x.entries.sortedWith { a, b -> compareTerms(a.first, b.first) }
                .map { (k, v) -> callRecursive(k) to callRecursive(v) })
            is ArrayCompr, is SetCompr, is ObjectCompr -> move(x, moved, with)
            else -> x
        }
    }(t)

    /** A new local, and the expression `local = t` in [moved]. */
    private fun move(t: Term, moved: MutableList<Expr>, with: List<With>): Var =
        local().also { moved += Expr(TermExpr(eq(it, t)), with) }

    private fun local() = Var("\$opa${locals++}")
}

private fun eq(a: Term, b: Term) = Call(Ref(Var("eq"), emptyList()), listOf(a, b))

/** Returns true if [v] is `input` or `data`, a ref of OPA. */
private fun isRoot(v: Var) = v.name == "input" || v.name == "data"

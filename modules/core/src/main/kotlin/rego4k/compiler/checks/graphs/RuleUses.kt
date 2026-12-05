package rego4k.compiler.checks.graphs

import rego4k.ast.Expr
import rego4k.ast.Rule
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.ArrayTerm
import rego4k.ast.terms.Call
import rego4k.ast.terms.ObjectTerm
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.SetTerm
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.ast.traversals.nodes
import rego4k.optins.Rego4kVolatile
import rego4k.values.Num
import rego4k.values.Value

/** The most values that the function gives for one ref or one var, as in OPA. If there are more, a key can select each key. */
private const val MAX_VALUES = 64

/**
 * The paths of the refs into `data` of a [branch] of a rule, and of the functions that it calls (`walkRuleDependencies`
 * in OPA). A key that is not known is null: it can select each key. If an expression before the ref binds a var to a
 * constant or to the items of a constant collection, each value gives a path:
 *
 * ```rego
 * p if { some x in ["a", "b"]; data[x].p }    # data.a.p and data.b.p
 * ```
 */
@Rego4kVolatile fun ruleUses(branch: Rule): List<List<Value?>> {
    val known = HashMap<String, List<Term>>()
    val uses = mutableListOf<List<Value?>>()
    fun addUses(roots: List<Any>) {
        nodes(roots).filterIsInstance<Ref>().filter { it.headVar?.name == "data" }.flatMapTo(uses) { paths(it, known) }
    }
    for (e in (branch as? Rule.Defined)?.body.orEmpty()) {
        addUses(listOf(e))
        binding(e, known)?.let { (name, values) -> known.putIfAbsent(name, values) }
    }
    val head = branch.head
    addUses(listOf(head.ref) + head.args.orEmpty() + listOfNotNull(head.key, head.value))
    return uses
}

/** The paths that [ref] can have with the [known] values of the vars. */
private fun paths(ref: Ref, known: Map<String, List<Term>>): List<List<Value?>> =
    ref.path.fold(listOf(emptyList())) { paths, key ->
        // With no value, the body is never true. As in OPA, the ref then keeps its paths.
        val values = if (key is Scalar) null else values(key, known)?.ifEmpty { null }?.takeIf { paths.size * it.size <= MAX_VALUES }
        val keys = values?.map { (it as? Scalar)?.value } ?: listOf((key as? Scalar)?.value)
        paths.flatMap { path -> keys.map { path + it } }
    }

/** The var that the equality [e] binds, and its constant values, or null if [e] binds no such var. */
private fun binding(e: Expr, known: Map<String, List<Term>>): Pair<String, List<Term>>? {
    val call = ((e.kind as? TermExpr)?.term as? Call)?.takeIf { (it.opName == "eq" || it.opName == "assign") && it.args.size == 2 && e.with.isEmpty() } ?: return null
    return listOf(call.args, call.args.reversed()).firstNotNullOfOrNull { (v, t) -> if (v is Var) values(t, known)?.let { v.name to it } else null }
}

/** The constant terms that [t] can be, or null if they are not known. */
private fun values(t: Term, known: Map<String, List<Term>>): List<Term>? = when {
    t is Var -> known[t.name]
    t is Ref -> t.path.fold(values(t.head, known)) { values, key ->
        values?.map { if (isConstant(key)) listOfNotNull(member(it, key)) else members(it) ?: return null }?.flatten()?.takeIf { it.size <= MAX_VALUES }
    }
    isConstant(t) -> listOf(t)
    else -> null
}

private fun isConstant(t: Term) = nodes(listOf(t)).all { it is Scalar || it is ArrayTerm || it is SetTerm || it is ObjectTerm }

/** The items of a constant [collection], or the values of an object. Null if it is not a collection. */
private fun members(collection: Term): List<Term>? = when (collection) {
    is ArrayTerm -> collection.items
    is SetTerm -> collection.items
    is ObjectTerm -> collection.entries.map { it.second }
    else -> null
}

/** The value of a constant [collection] at the constant [key], or null if it has none. */
private fun member(collection: Term, key: Term): Term? = when (collection) {
    is ArrayTerm -> ((key as? Scalar)?.value as? Num)?.toIntOrNull()?.let { collection.items.getOrNull(it) }
    is SetTerm -> collection.items.find { it == key }
    is ObjectTerm -> collection.entries.find { it.first == key }?.second
    else -> null
}

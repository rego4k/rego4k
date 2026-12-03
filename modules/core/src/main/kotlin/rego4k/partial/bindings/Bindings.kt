package rego4k.partial.bindings

import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.With
import rego4k.ast.exprkinds.Block
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.Logic
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.ArrayCompr
import rego4k.ast.terms.ArrayTerm
import rego4k.ast.terms.Call
import rego4k.ast.terms.ObjectCompr
import rego4k.ast.terms.ObjectTerm
import rego4k.ast.terms.Ref
import rego4k.ast.terms.SetCompr
import rego4k.ast.terms.SetTerm
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.partial.terms.arrayOf
import rego4k.partial.terms.joined
import rego4k.partial.terms.objectOf
import rego4k.partial.terms.setOf

/**
 * The binding list of one query, rule body or comprehension body, as OPA's `bindings`: each var maps to a term and to
 * the binding list of that term. [id] is the number of the query. The partial evaluator adds it to the name of a var
 * when a term leaves its binding list (see [plugNamespaced]).
 */
class Bindings(val id: Long) {
    /** The term of a var, and the binding list of the term. */
    private class Bound(val term: Term, val bindings: Bindings)

    /** The bindings in the order of the binds. OPA keeps them in this order while it has 16 or less. */
    private val values = LinkedHashMap<Var, Bound>()

    /** Binds [v] to [t] of the binding list [other]. Returns the function that removes the binding. */
    fun bind(v: Var, t: Term, other: Bindings): () -> Unit {
        values[v] = Bound(t, other)
        return { values.remove(v) }
    }

    /** The term of [t] after its bindings, and the binding list of that term. A term that is not a bound var stays. */
    fun apply(t: Term): Pair<Term, Bindings> {
        if (t !is Var) return t to this
        val bound = values[t] ?: return t to this
        return bound.bindings.apply(bound.term)
    }

    /** [t] with each bound var replaced by its term. */
    fun plug(t: Term): Term = plugNamespaced(t, null)

    /**
     * [t] with each bound var replaced by its term. If [caller] is not null and is not this list, each var that stays
     * gets the number of its binding list as a suffix, as OPA's `PlugNamespaced`: `x` of query 3 becomes `x3`. `input`
     * and `data` stay. A ground collection becomes a value (see `arrayOf`).
     */
    fun plugNamespaced(t: Term, caller: Bindings?): Term = when (t) {
        is Var -> {
            val (b, next) = apply(t)
            if (b !== t || next !== this) next.plugNamespaced(b, caller) else namespaceVar(t, caller)
        }
        is ArrayTerm -> arrayOf(t.items.map { plugNamespaced(it, caller) })
        is SetTerm -> setOf(t.items.map { plugNamespaced(it, caller) })
        is ObjectTerm -> objectOf(t.entries.map { (k, v) -> plugNamespaced(k, caller) to plugNamespaced(v, caller) })
        is Ref -> joined(plugNamespaced(t.head, caller), t.path.map { plugNamespaced(it, caller) })
        is Call -> t.copy(args = t.args.map { plugNamespaced(it, caller) })
        else -> t
    }

    /** [v] with the suffix of this list, if [caller] is another list and [v] is not a root document. */
    fun namespaceVar(v: Var, caller: Bindings?): Var =
        if (caller != null && caller !== this && v.name != "input" && v.name != "data") Var(v.name + id) else v

    /** Calls [f] with each bound var and its term, plugged and namespaced for [caller], in the order of the binds. */
    fun forEach(caller: Bindings, f: (Var, Term) -> Unit) {
        for (v in values.keys.toList()) f(v, plugNamespaced(v, caller))
    }

    /**
     * [t] with the vars namespaced for [caller], without plugging (OPA's `Namespace`). The vars of the bodies of
     * comprehensions are namespaced too.
     */
    fun namespace(t: Term, caller: Bindings): Term = when (t) {
        is Var -> namespaceVar(t, caller)
        is ArrayTerm -> arrayOf(t.items.map { namespace(it, caller) })
        is SetTerm -> setOf(t.items.map { namespace(it, caller) })
        is ObjectTerm -> objectOf(t.entries.map { (k, v) -> namespace(k, caller) to namespace(v, caller) })
        is Ref -> joined(namespace(t.head, caller), t.path.map { namespace(it, caller) })
        is Call -> t.copy(args = t.args.map { namespace(it, caller) })
        is ArrayCompr -> t.copy(head = namespace(t.head, caller), body = namespace(t.body, caller))
        is SetCompr -> t.copy(head = namespace(t.head, caller), body = namespace(t.body, caller))
        is ObjectCompr -> t.copy(key = namespace(t.key, caller), value = namespace(t.value, caller), body = namespace(t.body, caller))
        else -> t
    }

    /** The [body] with the vars of each expression namespaced for [caller]. */
    fun namespace(body: Body, caller: Bindings): Body = body.map { namespace(it, caller) }

    private fun namespace(e: Expr, caller: Bindings): Expr {
        val kind = when (val k = e.kind) {
            is TermExpr -> TermExpr(namespace(k.term, caller))
            is Not -> Not(namespace(k.expr, caller))
            is Every -> Every(k.key?.let { namespace(it, caller) }, namespace(k.value, caller), namespace(k.domain, caller), namespace(k.body, caller))
            is Block -> Block(namespace(k.body, caller))
            is Logic.And -> Logic.And(namespace(k.left, caller), namespace(k.right, caller))
            is Logic.Or -> Logic.Or(namespace(k.left, caller), namespace(k.right, caller))
            else -> k
        }
        return e.copy(kind = kind, with = e.with.map { With(namespace(it.target, caller) as Ref, namespace(it.value, caller)) })
    }

    override fun toString() = "($id: ${values.entries.joinToString { "${it.key.name}=${it.value.term}" }})"
}

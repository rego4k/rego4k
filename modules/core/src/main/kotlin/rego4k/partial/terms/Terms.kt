package rego4k.partial.terms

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
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.SetCompr
import rego4k.ast.terms.SetTerm
import rego4k.ast.terms.TemplateString
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.SetV
import rego4k.values.Value

// The terms of the partial evaluator. A ground array, set or object is a `Scalar` that holds its value. Thus two
// ground terms are equal if and only if their values are equal, as in OPA.

/** The array of [items]: a [Scalar] if each item is a [Scalar]. */
fun arrayOf(items: List<Term>): Term =
    if (items.all { it is Scalar }) Scalar(Arr(items.map { (it as Scalar).value })) else ArrayTerm(items)

/** The set of [items]: a [Scalar] if each item is a [Scalar]. The items of a set term are in OPA's order, without duplicates. */
fun setOf(items: List<Term>): Term =
    if (items.all { it is Scalar }) Scalar(SetV(items.map { (it as Scalar).value })) else SetTerm(items.distinct().sortedWith(::compareTerms))

/** The object of [entries]: a [Scalar] if each key and each value is a [Scalar]. A later entry replaces an entry with an equal key. */
fun objectOf(entries: List<Pair<Term, Term>>): Term {
    if (entries.all { (k, v) -> k is Scalar && v is Scalar }) return Scalar(Obj(entries.map { (k, v) -> (k as Scalar).value to (v as Scalar).value }))
    val byKey = LinkedHashMap<Term, Term>()
    entries.forEach { (k, v) -> byKey[k] = v }
    return ObjectTerm(byKey.entries.map { it.key to it.value }.sortedWith { a, b -> compareTerms(a.first, b.first) })
}

/** The terms of the items of the array [t], or null if [t] is not an array. */
fun arrayItems(t: Term): List<Term>? = when (t) {
    is ArrayTerm -> t.items
    is Scalar -> (t.value as? Arr)?.items?.map(::Scalar)
    else -> null
}

/** The terms of the entries of the object [t], or null if [t] is not an object. */
fun objectEntries(t: Term): List<Pair<Term, Term>>? = when (t) {
    is ObjectTerm -> t.entries
    is Scalar -> (t.value as? Obj)?.entries?.map { Scalar(it.key) to Scalar(it.value) }
    else -> null
}

/** The terms of the items of the set [t], or null if [t] is not a set. */
fun setItems(t: Term): List<Term>? = when (t) {
    is SetTerm -> t.items
    is Scalar -> (t.value as? SetV)?.map(::Scalar)
    else -> null
}

/** The terms of the ref [r]: its head, then its path. */
fun Ref.terms(): List<Term> = listOf(head) + path

/** The ref of [head] and [path]. If [head] is a ref, the ref continues it, so a var bound to a ref gives one ref. */
fun joined(head: Term, path: List<Term>): Ref = if (head is Ref) Ref(head.head, head.path + path, head.location) else Ref(head, path)

/** The ref of [terms]: the first term is the head. */
fun refOf(terms: List<Term>): Ref = Ref(terms[0], terms.drop(1))

/** True if [prefix] is a prefix of the terms of this ref (OPA's `Ref.HasPrefix`). */
fun Ref.hasPrefix(prefix: List<Term>): Boolean {
    val terms = terms()
    return prefix.size <= terms.size && prefix.indices.all { terms[it] == prefix[it] }
}

/** True if [t] has no var, as OPA's `IsGround`. The head of a ref does not count, so `input.x` is ground. */
fun isGround(t: Term): Boolean = when (t) {
    is Scalar -> true
    is Var -> false
    is Ref -> t.path.all(::isGround)
    is Call -> t.args.all(::isGround)
    is ArrayTerm -> t.items.all(::isGround)
    is SetTerm -> t.items.all(::isGround)
    is ObjectTerm -> t.entries.all { (k, v) -> isGround(k) && isGround(v) }
    is ArrayCompr, is SetCompr, is ObjectCompr, is TemplateString -> false
}

/** True if [t] has no var, ref, call or comprehension (OPA's `IsConstant`). */
fun isConstant(t: Term): Boolean = when (t) {
    is Scalar -> true
    is ArrayTerm -> t.items.all(::isConstant)
    is SetTerm -> t.items.all(::isConstant)
    is ObjectTerm -> t.entries.all { (k, v) -> isConstant(k) && isConstant(v) }
    else -> false
}

/** True if [t] is a comprehension. */
fun isComprehension(t: Term) = t is ArrayCompr || t is SetCompr || t is ObjectCompr

/**
 * The vars of [t], in the order of a walk. If [refHeads] is false, the walk skips the head of each ref. If [closures]
 * is false, it skips the bodies and the heads of comprehensions.
 */
@JvmOverloads fun termVars(t: Term, refHeads: Boolean = true, closures: Boolean = true, out: MutableSet<Var> = LinkedHashSet()): MutableSet<Var> {
    when (t) {
        is Var -> out += t
        is Scalar, is TemplateString -> {}
        is Ref -> {
            if (refHeads || t.head !is Var) termVars(t.head, refHeads, closures, out)
            t.path.forEach { termVars(it, refHeads, closures, out) }
        }
        is Call -> t.args.forEach { termVars(it, refHeads, closures, out) }
        is ArrayTerm -> t.items.forEach { termVars(it, refHeads, closures, out) }
        is SetTerm -> t.items.forEach { termVars(it, refHeads, closures, out) }
        is ObjectTerm -> t.entries.forEach { (k, v) -> termVars(k, refHeads, closures, out); termVars(v, refHeads, closures, out) }
        is ArrayCompr -> if (closures) { termVars(t.head, refHeads, true, out); bodyVars(t.body, refHeads, out) }
        is SetCompr -> if (closures) { termVars(t.head, refHeads, true, out); bodyVars(t.body, refHeads, out) }
        is ObjectCompr -> if (closures) { termVars(t.key, refHeads, true, out); termVars(t.value, refHeads, true, out); bodyVars(t.body, refHeads, out) }
    }
    return out
}

/** The vars of [body], with the vars of its closures. The operator of a call is not a var of the body. */
@JvmOverloads fun bodyVars(body: Body, refHeads: Boolean = true, out: MutableSet<Var> = LinkedHashSet()): MutableSet<Var> {
    body.forEach { exprVars(it, refHeads, true, out) }
    return out
}

/** The vars of [e]: the vars of its terms and of its `with` values. If [closures] is false, the walk skips the closures. */
@JvmOverloads fun exprVars(e: Expr, refHeads: Boolean = true, closures: Boolean = true, out: MutableSet<Var> = LinkedHashSet()): MutableSet<Var> {
    when (val k = e.kind) {
        is TermExpr -> {
            val t = k.term
            if (t is Call) t.args.forEach { termVars(it, refHeads, closures, out) } else termVars(t, refHeads, closures, out)
        }
        is Not -> exprVars(k.expr, refHeads, closures, out)
        is Every -> {
            k.key?.let { termVars(it, refHeads, closures, out) }
            termVars(k.value, refHeads, closures, out)
            termVars(k.domain, refHeads, closures, out)
            if (closures) bodyVars(k.body, refHeads, out)
        }
        is SomeDecl -> out += k.vars
        is SomeIn -> listOfNotNull(k.key, k.value, k.collection).forEach { termVars(it, refHeads, closures, out) }
        is Block -> if (closures) bodyVars(k.body, refHeads, out)
        is Logic -> { exprVars(k.left, refHeads, closures, out); exprVars(k.right, refHeads, closures, out) }
    }
    e.with.forEach { termVars(it.value, refHeads, closures, out) }
    return out
}

/** The rank of the kind of [t] in OPA's order of terms (`valueSortOrder`). A ground collection has the rank of its kind. */
private fun rank(t: Term): Int = when (t) {
    is Scalar -> t.value.sortOrder
    is TemplateString -> 4
    is Var -> 5
    is Ref -> 6
    is ArrayTerm -> 7
    is ObjectTerm -> 8
    is SetTerm -> 9
    is ArrayCompr -> 10
    is ObjectCompr -> 11
    is SetCompr -> 12
    is Call -> 13
}

/**
 * Compares two terms in OPA's order (`ast.Compare`): first the kind, then the content. A ground collection compares
 * with a collection term of its kind item by item. Comprehensions compare by their text.
 */
fun compareTerms(a: Term, b: Term): Int {
    val c = rank(a).compareTo(rank(b))
    if (c != 0) return c
    if (a is Scalar && b is Scalar) return a.value.compareTo(b.value)
    return when (a) {
        is Var -> a.name.compareTo((b as Var).name)
        is Ref -> compareLists(a.terms(), (b as Ref).terms())
        is Call -> compareLists(listOf<Term>(a.op) + a.args, listOf<Term>((b as Call).op) + b.args)
        is ArrayTerm, is Scalar -> when {
            arrayItems(a) != null -> compareLists(arrayItems(a)!!, arrayItems(b)!!)
            setItems(a) != null -> compareLists(setItems(a)!!, setItems(b)!!)
            else -> compareEntries(objectEntries(a)!!, objectEntries(b)!!)
        }
        is SetTerm -> compareLists(setItems(a)!!, setItems(b)!!)
        is ObjectTerm -> compareEntries(objectEntries(a)!!, objectEntries(b)!!)
        else -> a.toString().compareTo(b.toString())
    }
}

/** Compares two lists of terms item by item, then by their sizes. */
fun compareLists(a: List<Term>, b: List<Term>): Int {
    for (i in 0 until minOf(a.size, b.size)) compareTerms(a[i], b[i]).let { if (it != 0) return it }
    return a.size.compareTo(b.size)
}

/** Compares the entries of two objects: the keys and values in order, then the sizes, as OPA's `objectCompare`. */
private fun compareEntries(a: List<Pair<Term, Term>>, b: List<Pair<Term, Term>>): Int {
    for (i in 0 until minOf(a.size, b.size)) {
        compareTerms(a[i].first, b[i].first).let { if (it != 0) return it }
        compareTerms(a[i].second, b[i].second).let { if (it != 0) return it }
    }
    return a.size.compareTo(b.size)
}

/** The value of the ground term [t], or null if [t] is not a value (a var, a ref, a call or a comprehension in it). */
fun valueOf(t: Term): Value? = when (t) {
    is Scalar -> t.value
    is ArrayTerm -> t.items.map { valueOf(it) ?: return null }.let(::Arr)
    is SetTerm -> t.items.map { valueOf(it) ?: return null }.let { SetV(it) }
    is ObjectTerm -> t.entries.map { (k, v) -> (valueOf(k) ?: return null) to (valueOf(v) ?: return null) }.let { Obj(it) }
    else -> null
}

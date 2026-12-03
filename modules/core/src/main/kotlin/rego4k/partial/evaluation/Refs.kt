package rego4k.partial.evaluation

import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.partial.bindings.Bindings
import rego4k.partial.forms.OpaNode
import rego4k.partial.terms.arrayItems
import rego4k.partial.terms.isGround
import rego4k.partial.terms.objectEntries
import rego4k.partial.terms.objectOf
import rego4k.partial.terms.refOf
import rego4k.partial.terms.setItems
import rego4k.values.Arr
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.SetV
import rego4k.values.Value

/**
 * The evaluation of a ref into `data` (OPA's `evalTree`): it walks the rule tree and the base data together. At a node
 * with rules, the rules give the document (see [EvalVirtual]). [plugged] holds the keys of [ref] up to [pos], plugged.
 */
class EvalTree(
    private val e: Eval,
    private val ref: List<Term>,
    private val pos: Int,
    private val plugged: MutableList<Term>,
    private val bindings: Bindings,
    private val rterm: Term,
    private val rbindings: Bindings,
    private val node: OpaNode?,
) {
    fun eval(iter: Iter) {
        if (ref.size == pos) return finish(iter)
        val key = bindings.plug(ref[pos])
        if (isGround(key)) return next(iter, key)
        enumerate(iter)
    }

    private fun finish(iter: Iter) {
        if (e.unknownRef(plugged, bindings)) return e.saveUnify(refOf(plugged.toList()), rterm, bindings, rbindings, iter)
        val v = extent() ?: return
        e.biunify(rterm, v, rbindings, bindings, iter)
    }

    private fun next(iter: Iter, key: Term) {
        plugged[pos] = key
        val prefix = plugged.subList(0, pos + 1).toList()
        var child: OpaNode? = null
        if (!e.s.prefixed(prefix) && node != null) {
            child = (key as? Scalar)?.let { node.child(it.value) }
            if (child != null && child.all.isNotEmpty()) return EvalVirtual(e, ref, plugged, pos, bindings, rterm, rbindings, child).eval(iter)
        }
        EvalTree(e, ref, pos + 1, plugged, bindings, rterm, rbindings, child).eval(iter)
    }

    private fun enumerate(iter: Iter) {
        val prefix = plugged.subList(0, pos).toList()
        if (e.s.inlining.disabled(prefix, true)) return e.saveUnify(refOf(plugged.toList()), rterm, bindings, rbindings, iter)
        val doc = try {
            e.resolve(prefix)
        } catch (_: UnknownValue) {
            return e.saveUnify(refOf(plugged.toList()), rterm, bindings, rbindings, iter)
        }
        val keys = docKeys(doc)
        for (k in keys) e.biunify(k, ref[pos], bindings, bindings) { next(iter, k) }
        if (node == null) return
        for (name in node.children.keys) {
            val key = Scalar(name)
            if (key in keys) continue
            e.biunify(key, ref[pos], bindings, bindings) { next(iter, key) }
        }
    }

    /** The document at the end of the ref: the base data merged with the values of the rules below the node. */
    private fun extent(): Term? {
        val base = e.resolve(plugged)
        val virtual = leaves(plugged.toList(), node)
        if (virtual == null) return base?.let(::Scalar)
        if (base == null) return virtual
        return mergeTerms(Scalar(base), virtual)
    }

    /** The values of the rules below [node], as an object, or null without a node (OPA's `leaves`). */
    private fun leaves(path: List<Term>, node: OpaNode?): Term? {
        if (this.node == null || node == null) return null
        val entries = ArrayList<Pair<Term, Term>>()
        for ((name, child) in node.children) {
            val key = Scalar(name)
            val childPath = path + key
            var save: Term? = null
            if (child.all.isNotEmpty()) {
                val rterm = Var("\$_leaf")
                e.unify(refOf(childPath), rterm) { save = e.bindings.plug(rterm) }
            } else {
                save = leaves(childPath, child)
            }
            save?.let { entries += key to it }
        }
        return objectOf(entries)
    }
}

/** The error of a read of an unknown document (OPA's `UnknownValueErr`). */
class UnknownValue : RuntimeException(null, null, false, false)

/**
 * The base document at [ref] (a ref into `data`), with the values of the `with` modifiers on `data` (OPA's
 * `Resolve`). Throws [UnknownValue] if the document is unknown. Null if it is undefined.
 */
fun Eval.resolve(ref: List<Term>): Value? {
    if (s.inlining.disabled(ref, true) || s.saveSet.contains(refOf(ref), null)) throw UnknownValue()
    val path = ref.drop(1)
    val replaced = data?.let { find(it, path) }?.let { (it as? Scalar)?.value }
    if (s.prefixed(ref)) return replaced
    val base = storageFind(s.data, path)
    if (replaced == null) return base
    if (base == null) return replaced
    return (mergeTerms(Scalar(replaced), Scalar(base)) as Scalar).value
}

/**
 * The value at [path] in the base [data], or null, as OPA's store reads it: each key is the text of a string or a
 * number (`data[2]` reads the key `"2"`), and an index of an array is that text too.
 */
private fun storageFind(data: Value, path: List<Term>): Value? = path.fold(data as Value?) { doc, key ->
    val text = when (val k = (key as? Scalar)?.value) {
        is rego4k.values.Str -> k.value
        is Num -> k.text
        else -> return null
    }
    when (doc) {
        is Obj -> doc[text]
        is Arr -> text.toIntOrNull()?.let { doc.items.getOrNull(it) }
        else -> null
    }
}

/** The term at [path] in [t], or null if a key is missing. Each key of [path] must be ground. */
fun find(t: Term, path: List<Term>): Term? = path.fold(t as Term?) { doc, key -> doc?.let { get(it, key) } }

/** The term at the ground [key] of the collection [doc], or null. */
fun get(doc: Term, key: Term): Term? {
    if (doc is Scalar) {
        val k = (key as? Scalar)?.value ?: return null
        return when (val v = doc.value) {
            is Obj -> v[k]?.let(::Scalar)
            is Arr -> (k as? Num)?.toIntOrNull()?.let { i -> v.items.getOrNull(i) }?.let(::Scalar)
            is SetV -> if (k in v) key else null
            else -> null
        }
    }
    objectEntries(doc)?.let { entries -> return entries.firstOrNull { it.first == key }?.second }
    arrayItems(doc)?.let { items -> return ((key as? Scalar)?.value as? Num)?.toIntOrNull()?.let { items.getOrNull(it) } }
    setItems(doc)?.let { items -> return if (key in items) key else null }
    return null
}

/** The keys of the base document [doc]: the indexes of an array, the keys of an object, the items of a set. */
private fun docKeys(doc: Value?): List<Term> = when (doc) {
    is Arr -> doc.items.indices.map { Scalar(Num(it)) }
    is Obj -> doc.keys.map(::Scalar)
    is SetV -> doc.map(::Scalar)
    else -> emptyList()
}

/** [a] merged with [b] (OPA's `merge`): two objects merge key by key, and else the value of [a] stays. */
fun mergeTerms(a: Term, b: Term): Term {
    val x = objectEntries(a) ?: return a
    val y = objectEntries(b) ?: return a
    val merged = LinkedHashMap<Term, Term>()
    x.forEach { (k, v) -> merged[k] = y.firstOrNull { it.first == k }?.second?.let { w -> mergeTerms(v, w) } ?: v }
    y.forEach { (k, v) -> if (k !in merged) merged[k] = v }
    return objectOf(merged.map { it.key to it.value })
}

/**
 * The evaluation of a ref whose head is a term, for example `input.x[i]` or a local var (OPA's `evalTerm`): it walks the
 * [term] from the key at [pos]. An unknown below a known prefix is saved.
 */
class EvalTerm(
    private val e: Eval,
    private val ref: List<Term>,
    private val pos: Int,
    private val bindings: Bindings,
    private val term: Term,
    private val termBindings: Bindings,
    private val rterm: Term,
    private val rbindings: Bindings,
) {
    fun eval(iter: Iter) {
        if (ref.size == pos) return e.biunify(term, rterm, termBindings, rbindings, iter)
        if (e.s.saveSet.contains(term, termBindings)) return save(iter)
        val key = bindings.plug(ref[pos])
        if (isGround(key)) return next(iter, key)
        enumerate(iter)
    }

    private fun next(iter: Iter, key: Term) {
        unknownPath(key)?.let { return e.saveUnify(refOf(it), rterm, bindings, rbindings, iter) }
        val (t, b) = get(key) ?: return
        EvalTerm(e, ref, pos + 1, bindings, t, b, rterm, rbindings).eval(iter)
    }

    private fun pluggedPrefix(): List<Term> = ref.take(pos).map { bindings.plug(it) }

    /** The ref with [key] at [pos], if an unknown covers it. */
    private fun unknownPath(key: Term): List<Term>? {
        val path = ref.mapIndexed { i, t -> if (i == pos) key else bindings.plug(t) }
        return if (e.s.saveSet.covers(path.take(pos + 1))) path else null
    }

    private fun enumerate(iter: Iter) {
        val k = ref[pos]
        val items = arrayItems(term)
        when {
            items != null -> if (k is Var) {
                val (v, b) = bindings.apply(k)
                for (i in items.indices) {
                    val index = Scalar(Num(i))
                    if (v is Var) {
                        val undo = b.bind(v, index, b)
                        try { next(iter, index) } finally { undo() }
                    }
                }
            }
            objectEntries(term) != null -> for ((key, _) in objectEntries(term)!!) e.biunify(key, k, termBindings, bindings) { next(iter, termBindings.plug(key)) }
            setItems(term) != null -> for (item in setItems(term)!!) e.biunify(item, k, termBindings, bindings) { next(iter, termBindings.plug(item)) }
        }
        enumerateUnknownKeys(iter)
    }

    /** Saves the ref for each key that an unknown has below the plugged prefix, and that the term does not have. */
    private fun enumerateUnknownKeys(iter: Iter) {
        val prefix = pluggedPrefix()
        for (k in e.s.saveSet.keys(prefix)) {
            if (get(k) != null) continue
            val path = prefix + k + ref.drop(pos + 1).map { bindings.plug(it) }
            if (!e.s.saveSet.containsOverlapping(refOf(path), bindings)) continue
            e.biunify(k, ref[pos], bindings, bindings) { e.saveUnify(refOf(path), rterm, bindings, rbindings, iter) }
        }
    }

    /** The term at [key] of the term, with its binding list, or null. */
    private fun get(key: Term): Pair<Term, Bindings>? {
        val items = setItems(term)
        if (items != null && !isGround(term)) {
            return if (items.any { termBindings.plug(it) == key }) termBindings.apply(key) else null
        }
        val entries = objectEntries(term)
        if (entries != null && !isGround(term)) {
            val value = entries.firstOrNull { termBindings.plug(it.first) == key }?.second ?: return null
            return termBindings.apply(value)
        }
        return get(term, key)?.let { termBindings.apply(it) }
    }

    /** The term is unknown: a new var takes its value, and the ref continues from the var. */
    private fun save(iter: Iter) {
        val v = Var("\$_ref_${e.s.nextVar++}")
        e.biunify(term, v, termBindings, bindings) {
            e.biunify(Ref(v, ref.drop(pos)), rterm, bindings, rbindings, iter)
        }
    }
}

package rego4k.eval

import rego4k.*
import rego4k.ast.*
import rego4k.ast.term.*
import rego4k.compile.RuleNode

// Refs and the data document: base data, virtual documents from rules, and `with` overrides of data.

internal fun Evaluator.evalRef(ref: Ref, ctx: Ctx, env: Env, k: KV): Boolean {
    val head = ref.head
    if (head is Var) {
        val bound = env[head.name]
        return when {
            bound != null -> walkPath(bound, ref.path, 0, ctx, env, k)
            head.name == "input" -> ctx.input?.let { walkPath(it, ref.path, 0, ctx, env, k) } ?: true
            head.name == "data" -> evalDataRef(ref.path, root, ArrayList(), 0, ctx, env, k)
            else -> throw RegoException(RegoException.INTERNAL, "var ${head.name} is unbound")
        }
    }
    return evalTerm(head, ctx, env) { walkPath(it, ref.path, 0, ctx, env, k) }
}

internal fun Evaluator.isPattern(t: Term, env: Env): Boolean = when (t) {
    is Var -> !env.isBound(t.name) && t.name != "input" && t.name != "data"
    is ArrayTerm -> t.items.any { isPattern(it, env) }
    is ObjectTerm -> t.entries.any { isPattern(it.second, env) }
    else -> false
}

internal fun Evaluator.walkPath(v: Value, path: List<Term>, i: Int, ctx: Ctx, env: Env, k: KV, storeKeys: Boolean = false): Boolean {
    if (i == path.size) return k(v)
    val p = path[i]
    if (isPattern(p, env)) {
        return iterate(v) { key, child -> unifyValue(p, key, ctx, env) { walkPath(child, path, i + 1, ctx, env, k, storeKeys) } }
    }
    return evalTerm(p, ctx, env) { key ->
        val child = if (storeKeys) storeIndex(v, key) else v.index(key)
        if (child == null) true else walkPath(child, path, i + 1, ctx, env, k, storeKeys)
    }
}

internal fun Evaluator.evalDataRef(path: List<Term>, node: RuleNode, prefix: ArrayList<Value>, i: Int, ctx: Ctx, env: Env, k: KV): Boolean {
    if (i == path.size || node.rules.any { it.kind != RuleKind.FUNCTION } || overrideCovers(prefix, ctx) || isPattern(path[i], env)) {
        val v = docValue(prefix.toList(), ctx) ?: return true
        return walkPath(v, path, i, ctx, env, k, storeKeys = true)
    }
    return evalTerm(path[i], ctx, env) { key ->
        val name = when (key) { is Str -> key.value; is Num -> key.toString(); else -> null }
        val child = name?.let { node.children[it] }
        if (child != null) {
            prefix.add(Str(name))
            val r = evalDataRef(path, child, prefix, i + 1, ctx, env, k)
            prefix.removeAt(prefix.size - 1)
            r
        } else {
            val v = docValue(prefix + key, ctx)
            if (v == null) true else walkPath(v, path, i + 1, ctx, env, k, storeKeys = true)
        }
    }
}

/** The store uses string keys for objects. Thus `data.x[1]` reads `data.x["1"]`. */
internal fun Evaluator.storeIndex(v: Value, key: Value): Value? =
    v.index(key) ?: if (key is Num && v is Obj) v[Str(key.toString())] else null

internal fun Evaluator.overrideCovers(prefix: List<Value>, ctx: Ctx) =
    ctx.dataOverrides.any { (p, _) -> p.size <= prefix.size && prefix.subList(0, p.size) == p }

/** Returns the full value of the document at [prefix]. This is the base data merged with the rules, with the overrides applied. */
internal fun Evaluator.docValue(prefix: List<Value>, ctx: Ctx): Value? {
    ctx.docCache[prefix]?.let { return if (it === Undefined) null else it as Value }
    val v = computeDocValue(prefix, ctx)
    ctx.docCache[prefix] = v ?: Undefined
    return v
}

internal fun Evaluator.computeDocValue(prefix: List<Value>, ctx: Ctx): Value? {
    // An override at or above this path replaces it.
    ctx.dataOverrides.lastOrNull { (p, _) -> p.size <= prefix.size && prefix.subList(0, p.size) == p }?.let { (p, value) ->
        var v: Value? = indexPath(value, prefix.subList(p.size, prefix.size))
        ctx.dataOverrides.filter { (q, _) -> q.size > prefix.size && q.subList(0, prefix.size) == prefix }.forEach { (q, value2) ->
            v = setPath(v, q.subList(prefix.size, q.size), value2)
        }
        return v
    }
    var base: Value? = baseData
    for (key in prefix) base = base?.let { storeIndex(it, key) }
    val node = if (prefix.all { it is Str }) root.find(prefix.map { (it as Str).value }) else null
    var v: Value? = if (node != null) mergeBase(base, virtualDoc(prefix, node, ctx)) else base
    ctx.dataOverrides.filter { (q, _) -> q.size > prefix.size && q.subList(0, prefix.size) == prefix }.forEach { (q, value) ->
        v = setPath(v, q.subList(prefix.size, q.size), value)
    }
    return v
}

/** The virtual document at [node]. It comes from rules only. */
internal fun Evaluator.virtualDoc(prefix: List<Value>, node: RuleNode, ctx: Ctx): Value? {
    ctx.virtualCache[node]?.let { return if (it === Undefined) null else it as Value }
    val v = virtualTree(prefix, node, ctx)?.let { freeze(it) }
    ctx.virtualCache[node] = v ?: Undefined
    return v
}

/**
 * Virtual documents as trees:
 * - A [Value] is a leaf that a rule produces. It is opaque: other rules must not write inside it.
 * - A [LinkedHashMap] is structure.
 * - A [LinkedHashSet] is a partial set leaf. Sets merge.
 */
internal fun Evaluator.virtualTree(prefix: List<Value>, node: RuleNode, ctx: Ctx): Any? {
    val hasRules = node.rules.any { it.kind != RuleKind.FUNCTION }
    var t: Any? = if (hasRules) ruleValue(node, prefix, ctx) else null
    for ((name, child) in node.children) {
        if (!exists(child)) continue
        val ct = virtualTree(prefix + Str(name), child, ctx) ?: continue
        t = mergeTree(t ?: LinkedHashMap<Value, Any>(), LinkedHashMap<Value, Any>().apply { put(Str(name), ct) })
    }
    if (t == null && !hasRules && exists(node)) t = LinkedHashMap<Value, Any>()
    return t
}

@Suppress("UNCHECKED_CAST")
internal fun Evaluator.mergeTree(a: Any, b: Any): Any = when {
    a is LinkedHashMap<*, *> && b is LinkedHashMap<*, *> -> {
        val out = LinkedHashMap(a as Map<Value, Any>)
        for ((k, bv) in b as Map<Value, Any>) out[k] = out[k]?.let { mergeTree(it, bv) } ?: bv
        out
    }
    a is LinkedHashSet<*> && b is LinkedHashSet<*> -> LinkedHashSet(a as Set<Value>).apply { addAll(b as Set<Value>) }
    a is Value && b is Value && a == b -> a
    else -> throw RegoException.conflict(null, "object keys must be unique")
}

@Suppress("UNCHECKED_CAST")
internal fun Evaluator.freeze(x: Any): Value = when (x) {
    is Value -> x
    is LinkedHashMap<*, *> -> Obj((x as Map<Value, Any>).map { (key, v) -> key to freeze(v) })
    is Set<*> -> SetV(x as Set<Value>)
    else -> error("unexpected $x")
}

/** At the same path, a base document has priority over a virtual document. */
internal fun Evaluator.mergeBase(base: Value?, virtual: Value?): Value? = when {
    base == null -> virtual
    virtual == null -> base
    base is Obj && virtual is Obj -> {
        var out: Obj = virtual
        for ((k, bv) in base.entries) out = out.with(k, mergeBase(bv, out[k])!!)
        out
    }
    else -> base
}


/** Returns true if a node appears in the data document. Packages, value rules and the parents of functions appear in it. */
internal fun Evaluator.exists(node: RuleNode): Boolean = existsMemo.getOrPut(node) {
    node.isPackage || node.rules.any { it.kind != RuleKind.FUNCTION } ||
        node.children.values.any { exists(it) || it.rules.any { r -> r.kind == RuleKind.FUNCTION } }
}

internal fun Evaluator.mergeObjects(a: Obj, b: Obj): Obj {
    var out = a
    for ((key, bv) in b.entries) {
        val av = out[key]
        out = out.with(key, if (av is Obj && bv is Obj) mergeObjects(av, bv) else bv)
    }
    return out
}

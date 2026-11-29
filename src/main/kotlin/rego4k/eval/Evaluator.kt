package rego4k.eval

import rego4k.*
import rego4k.ast.*
import rego4k.ast.term.*
import rego4k.ast.exprkind.*
import rego4k.compile.CompiledPolicy
import rego4k.compile.CompiledQuery
import rego4k.compile.CompiledRule
import rego4k.compile.RuleNode
import java.util.IdentityHashMap

/** Continuation for a solution. Return false to stop enumeration. */
internal typealias K = () -> Boolean
internal typealias KV = (Value) -> Boolean

/** Variable bindings with an undo trail. */
internal class Env {
    private val map = HashMap<String, Value>()
    private val trail = ArrayList<String>()
    operator fun get(name: String): Value? = map[name]
    fun isBound(name: String) = map.containsKey(name)
    fun mark() = trail.size
    fun bind(name: String, v: Value) { map[name] = v; trail.add(name) }
    fun undo(mark: Int) { while (trail.size > mark) map.remove(trail.removeAt(trail.size - 1)) }
}

internal sealed interface FuncOverride {
    data class Constant(val value: Value) : FuncOverride
    data class Function(val name: String) : FuncOverride
}

private object Undefined

/** Evaluation context: input, `with` overrides and caches. A `with` creates a child context. */
internal class Ctx(
    val input: Value?,
    val dataOverrides: List<Pair<List<Value>, Value>>,
    val funcOverrides: Map<String, FuncOverride>,
    val shared: Shared,
) {
    val docCache = HashMap<List<Value>, Any>()
    val ruleCache = IdentityHashMap<RuleNode, Any>()
    val virtualCache = IdentityHashMap<RuleNode, Any>()
    val fnCache = HashMap<Pair<List<String>, List<Value>>, Any>()
    /** Rule nodes being evaluated, for recursion detection. */
    val inProgress = IdentityHashMap<RuleNode, Boolean>()
}

/** State shared by every context of one query. */
internal class Shared(val strict: Boolean, val builtinContext: BuiltinContext)

class Evaluator internal constructor(
    private val policy: CompiledPolicy,
    private val builtins: Map<String, Builtin>,
    private val baseData: Value,
) {
    private val root: RuleNode get() = policy.root

    fun query(query: CompiledQuery, input: Value?, strict: Boolean = false, builtinContext: BuiltinContext = BuiltinContext()): List<Map<String, Value>> {
        val ctx = Ctx(input, emptyList(), emptyMap(), Shared(strict, builtinContext))
        val env = Env()
        val results = LinkedHashSet<Map<String, Value>>()
        evalBody(query.body, 0, ctx, env) {
            val row = LinkedHashMap<String, Value>()
            for (v in query.resultVars) env[v]?.let { row[v] = it }
            results += row
            true
        }
        return results.toList()
    }

    // ================================================================== bodies

    private fun evalBody(body: Body, i: Int, ctx: Ctx, env: Env, k: K): Boolean {
        if (i == body.size) return k()
        return evalExpr(body[i], ctx, env) { evalBody(body, i + 1, ctx, env, k) }
    }

    private fun evalExpr(e: Expr, ctx: Ctx, env: Env, k: K): Boolean {
        if (e.with.isNotEmpty()) return applyWiths(e.with, 0, ctx, ctx, env) { c -> evalExprNoWith(e, c, env, k) }
        return evalExprNoWith(e, ctx, env, k)
    }

    private fun evalExprNoWith(e: Expr, ctx: Ctx, env: Env, k: K): Boolean {
        if (e.negated) {
            var found = false
            evalExprKind(e, ctx, env) { found = true; false }
            return if (found) true else k()
        }
        return evalExprKind(e, ctx, env, k)
    }

    /** Evaluates the values of [withs] in [outer], building up [inner], then calls [body] with the result. */
    private fun applyWiths(withs: List<With>, i: Int, outer: Ctx, inner: Ctx, env: Env, body: (Ctx) -> Boolean): Boolean {
        if (i == withs.size) return body(inner)
        val w = withs[i]
        val target = w.target
        val headName = (target.head as Var).name
        val targetPath = target.path.map { (it as Scalar).value }

        // function mocks
        val fnTarget: String? = when {
            headName == "data" && isFunctionPath(targetPath) -> "data." + targetPath.joinToString(".") { (it as Str).value }
            headName != "data" && headName != "input" -> refToName(target)
            else -> null
        }
        if (fnTarget != null) {
            val replacement = functionReference(w.value, env)
            if (replacement != null) {
                val c = Ctx(inner.input, inner.dataOverrides, inner.funcOverrides + (fnTarget to FuncOverride.Function(replacement)), inner.shared)
                return applyWiths(withs, i + 1, outer, c, env, body)
            }
            return evalTerm(w.value, outer, env) { v ->
                val c = Ctx(inner.input, inner.dataOverrides, inner.funcOverrides + (fnTarget to FuncOverride.Constant(v)), inner.shared)
                applyWiths(withs, i + 1, outer, c, env, body)
            }
        }
        return evalTerm(w.value, outer, env) { v ->
            val c = if (headName == "input") {
                val newInput = if (targetPath.isEmpty()) v else setPath(inner.input, targetPath, v)
                Ctx(newInput, inner.dataOverrides, inner.funcOverrides, inner.shared)
            } else {
                Ctx(inner.input, inner.dataOverrides + (targetPath to v), inner.funcOverrides, inner.shared)
            }
            applyWiths(withs, i + 1, outer, c, env, body)
        }
    }

    private fun isFunctionPath(path: List<Value>): Boolean {
        if (path.any { it !is Str }) return false
        val node = root.find(path.map { (it as Str).value }) ?: return false
        return node.rules.any { it.kind == RuleKind.FUNCTION }
    }

    /** If [t] names a function (user-defined or builtin), returns its name. */
    private fun functionReference(t: Term, env: Env): String? = when {
        t is Ref && t.headVar?.name == "data" && t.path.all { it is Scalar && it.value is Str } &&
            isFunctionPath(t.path.map { (it as Scalar).value }) -> refToName(t)
        t is Var && !env.isBound(t.name) && t.name in builtins -> t.name
        t is Ref && t.headVar != null && !env.isBound(t.headVar!!.name) && t.path.all { it is Scalar && it.value is Str } &&
            refToName(t) in builtins -> refToName(t)
        else -> null
    }

    private fun evalExprKind(e: Expr, ctx: Ctx, env: Env, k: K): Boolean = when (val kind = e.kind) {
        is SomeDecl -> k()
        is SomeIn -> evalTerm(kind.collection, ctx, env) { coll ->
            iterate(coll) { key, value ->
                val kk = kind.key
                if (kk != null) unifyValue(kk, key, ctx, env) { unifyValue(kind.value, value, ctx, env, k) }
                else unifyValue(kind.value, value, ctx, env, k)
            }
        }
        is Every -> evalEvery(kind, ctx, env, k)
        is Block -> if (succeeds { kk -> evalBody(kind.body, 0, ctx, env, kk) }) k() else true
        is Logic -> {
            val left = succeeds { kk -> evalExpr(kind.left, ctx, env, kk) }
            val ok = when (kind) {
                is Logic.And -> left && succeeds { kk -> evalExpr(kind.right, ctx, env, kk) }
                is Logic.Or -> left || succeeds { kk -> evalExpr(kind.right, ctx, env, kk) }
            }
            if (ok) k() else true
        }
        is TermExpr -> evalTermExpr(kind.term, ctx, env, k)
    }

    /** Whether [f] reaches its continuation at least once (stops at the first success). */
    private inline fun succeeds(f: (K) -> Boolean): Boolean {
        var found = false
        f { found = true; false }
        return found
    }

    private fun evalEvery(every: Every, ctx: Ctx, env: Env, k: K): Boolean {
        var result = true
        var defined = false
        evalTerm(every.domain, ctx, env) { domain ->
            defined = true
            if (domain !is Arr && domain !is Obj && domain !is SetV) { result = false; return@evalTerm false }
            iterate(domain) { key, value ->
                var ok = false
                val step: K = { evalBody(every.body, 0, ctx, env) { ok = true; false } }
                val kk = every.key
                if (kk != null) unifyValue(kk, key, ctx, env) { unifyValue(every.value, value, ctx, env, step) }
                else unifyValue(every.value, value, ctx, env, step)
                if (!ok) result = false
                ok
            }
            false
        }
        return if (defined && result) k() else true
    }

    private fun iterate(coll: Value, f: (Value, Value) -> Boolean): Boolean {
        when (coll) {
            is Arr -> coll.items.forEachIndexed { i, v -> if (!f(Num(i), v)) return false }
            is Obj -> for ((key, v) in coll.entries.toList()) if (!f(key, v)) return false
            is SetV -> for (v in coll.toList()) if (!f(v, v)) return false
            else -> {}
        }
        return true
    }

    private fun evalTermExpr(t: Term, ctx: Ctx, env: Env, k: K): Boolean {
        if (t is Call) {
            when (t.opName) {
                "eq" -> return unify(t.args[0], t.args[1], ctx, env, k)
                "assign" -> return unify(t.args[0], t.args[1], ctx, env, k)
            }
            val arity = arityOf(t.opName)
            if (arity != null && t.args.size == arity + 1) {
                return evalCall(t, arity, ctx, env) { v -> unifyValue(t.args.last(), v, ctx, env, k) }
            }
        }
        return evalTerm(t, ctx, env) { v -> if (v == Bool.FALSE) true else k() }
    }

    // ================================================================== terms

    internal fun evalTerm(t: Term, ctx: Ctx, env: Env, k: KV): Boolean = when (t) {
        is Scalar -> k(t.value)
        is Var -> {
            val v = env[t.name]
            when {
                v != null -> k(v)
                t.name == "input" -> ctx.input?.let(k) ?: true
                t.name == "data" -> docValue(emptyList(), ctx)?.let(k) ?: true
                else -> throw RegoException(RegoException.INTERNAL, "var ${t.name} is unbound")
            }
        }
        is Ref -> evalRef(t, ctx, env, k)
        is ArrayTerm -> evalList(t.items, ctx, env) { k(Arr(it)) }
        is SetTerm -> evalList(t.items, ctx, env) { k(SetV(it)) }
        is ObjectTerm -> evalList(t.entries.flatMap { listOf(it.first, it.second) }, ctx, env) { vs ->
            k(Obj((vs.indices step 2).map { vs[it] to vs[it + 1] }))
        }
        is ArrayCompr -> {
            val out = ArrayList<Value>()
            evalBody(t.body, 0, ctx, env) { evalTerm(t.head, ctx, env) { out += it; true } }
            k(Arr(out))
        }
        is SetCompr -> {
            val out = ArrayList<Value>()
            evalBody(t.body, 0, ctx, env) { evalTerm(t.head, ctx, env) { out += it; true } }
            k(SetV(out))
        }
        is ObjectCompr -> {
            val out = LinkedHashMap<Value, Value>()
            evalBody(t.body, 0, ctx, env) {
                evalTerm(t.key, ctx, env) { key ->
                    evalTerm(t.value, ctx, env) { value ->
                        val prev = out.put(key, value)
                        if (prev != null && prev != value) throw RegoException.conflict(null, "object keys must be unique")
                        true
                    }
                }
            }
            k(Obj(out.toList()))
        }
        is Call -> {
            val arity = arityOf(t.opName) ?: t.args.size
            evalCall(t, arity, ctx, env, k)
        }
        is TemplateString -> evalTemplate(t, 0, StringBuilder(), ctx, env, k)
    }

    private fun evalTemplate(t: TemplateString, i: Int, sb: StringBuilder, ctx: Ctx, env: Env, k: KV): Boolean {
        if (i == t.parts.size) return k(Str(sb.toString()))
        val part = t.parts[i]
        if (part is String) {
            val len = sb.length
            sb.append(part)
            val r = evalTemplate(t, i + 1, sb, ctx, env, k)
            sb.setLength(len)
            return r
        }
        val values = ArrayList<Value>()
        if (part is Expr) {
            val term = (part.kind as TermExpr).term
            applyWiths(part.with, 0, ctx, ctx, env) { c -> evalTerm(term, c, env) { values += it; true } }
        } else evalTerm(part as Term, ctx, env) { values += it; true }
        val text = when {
            values.isEmpty() -> "<undefined>"
            else -> values.first().let { if (it is Str) it.value else Rego.format(it) }
        }
        val len = sb.length
        sb.append(text)
        val r = evalTemplate(t, i + 1, sb, ctx, env, k)
        sb.setLength(len)
        return r
    }

    /** Evaluates [terms] in an order that lets refs bind vars used by later terms, e.g. `x == a[x]`. */
    private fun evalList(terms: List<Term>, ctx: Ctx, env: Env, k: (List<Value>) -> Boolean): Boolean {
        val acc = arrayOfNulls<Value>(terms.size)
        val done = BooleanArray(terms.size)
        fun go(remaining: Int): Boolean {
            if (remaining == 0) return k(acc.map { it!! })
            var idx = -1
            for (i in terms.indices) if (!done[i] && canEval(terms[i], env)) { idx = i; break }
            if (idx < 0) idx = done.indexOfFirst { !it }
            done[idx] = true
            val r = evalTerm(terms[idx], ctx, env) { acc[idx] = it; go(remaining - 1) }
            done[idx] = false
            return r
        }
        return go(terms.size)
    }

    // ================================================================== refs

    private fun evalRef(ref: Ref, ctx: Ctx, env: Env, k: KV): Boolean {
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

    private fun isPattern(t: Term, env: Env): Boolean = when (t) {
        is Var -> !env.isBound(t.name) && t.name != "input" && t.name != "data"
        is ArrayTerm -> t.items.any { isPattern(it, env) }
        is ObjectTerm -> t.entries.any { isPattern(it.second, env) }
        else -> false
    }

    private fun walkPath(v: Value, path: List<Term>, i: Int, ctx: Ctx, env: Env, k: KV, storeKeys: Boolean = false): Boolean {
        if (i == path.size) return k(v)
        val p = path[i]
        if (isPattern(p, env)) {
            return iterate(v) { key, child -> unifyValue(p, key, ctx, env) { walkPath(child, path, i + 1, ctx, env, k, storeKeys) } }
        }
        return evalTerm(p, ctx, env) { key ->
            val child = if (storeKeys) storeIndex(v, key) else index(v, key)
            if (child == null) true else walkPath(child, path, i + 1, ctx, env, k, storeKeys)
        }
    }

    private fun evalDataRef(path: List<Term>, node: RuleNode, prefix: ArrayList<Value>, i: Int, ctx: Ctx, env: Env, k: KV): Boolean {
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

    /** The store addresses objects by string keys, so `data.x[1]` reads `data.x["1"]`. */
    private fun storeIndex(v: Value, key: Value): Value? =
        index(v, key) ?: if (key is Num && v is Obj) v[Str(key.toString())] else null

    private fun overrideCovers(prefix: List<Value>, ctx: Ctx) =
        ctx.dataOverrides.any { (p, _) -> p.size <= prefix.size && prefix.subList(0, p.size) == p }

    /** The full value of the document at [prefix]: base data merged with rules, with overrides applied. */
    private fun docValue(prefix: List<Value>, ctx: Ctx): Value? {
        ctx.docCache[prefix]?.let { return if (it === Undefined) null else it as Value }
        val v = computeDocValue(prefix, ctx)
        ctx.docCache[prefix] = v ?: Undefined
        return v
    }

    private fun computeDocValue(prefix: List<Value>, ctx: Ctx): Value? {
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

    /** The virtual document (rules only) at [node]. */
    private fun virtualDoc(prefix: List<Value>, node: RuleNode, ctx: Ctx): Value? {
        ctx.virtualCache[node]?.let { return if (it === Undefined) null else it as Value }
        val v = virtualTree(prefix, node, ctx)?.let { freeze(it) }
        ctx.virtualCache[node] = v ?: Undefined
        return v
    }

    /**
     * Virtual documents as trees: a [Value] is a leaf produced by a rule (opaque: other rules may not write
     * inside it), a [LinkedHashMap] is structure, and a [LinkedHashSet] is a partial set leaf (sets merge).
     */
    private fun virtualTree(prefix: List<Value>, node: RuleNode, ctx: Ctx): Any? {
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
    private fun mergeTree(a: Any, b: Any): Any = when {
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
    private fun freeze(x: Any): Value = when (x) {
        is Value -> x
        is LinkedHashMap<*, *> -> Obj((x as Map<Value, Any>).map { (key, v) -> key to freeze(v) })
        is Set<*> -> SetV(x as Set<Value>)
        else -> error("unexpected $x")
    }

    /** Base documents take precedence over virtual ones at the same path. */
    private fun mergeBase(base: Value?, virtual: Value?): Value? = when {
        base == null -> virtual
        virtual == null -> base
        base is Obj && virtual is Obj -> {
            var out: Obj = virtual
            for ((k, bv) in base.entries) out = out.with(k, mergeBase(bv, out[k])!!)
            out
        }
        else -> base
    }

    private val existsMemo = IdentityHashMap<RuleNode, Boolean>()

    /** Whether a node appears in the data document: packages, value rules, and the parents of functions. */
    private fun exists(node: RuleNode): Boolean = existsMemo.getOrPut(node) {
        node.isPackage || node.rules.any { it.kind != RuleKind.FUNCTION } ||
            node.children.values.any { exists(it) || it.rules.any { r -> r.kind == RuleKind.FUNCTION } }
    }

    private fun mergeObjects(a: Obj, b: Obj): Obj {
        var out = a
        for ((key, bv) in b.entries) {
            val av = out[key]
            out = out.with(key, if (av is Obj && bv is Obj) mergeObjects(av, bv) else bv)
        }
        return out
    }

    // ================================================================== rules

    private fun ruleValue(node: RuleNode, prefix: List<Value>, ctx: Ctx): Any? {
        ctx.ruleCache[node]?.let { return if (it === Undefined) null else it }
        if (ctx.inProgress.put(node, true) != null)
            throw RegoException(RegoException.RECURSION, "rule data.${prefix.joinToString(".") { (it as Str).value }} is recursive")
        try {
            val v = computeRuleValue(node, prefix, ctx)
            ctx.ruleCache[node] = v ?: Undefined
            return v
        } finally {
            ctx.inProgress.remove(node)
        }
    }

    private fun ruleName(prefix: List<Value>) = "data." + prefix.joinToString(".") { (it as Str).value }

    private fun computeRuleValue(node: RuleNode, prefix: List<Value>, ctx: Ctx): Any? {
        val rules = node.rules.filter { it.kind != RuleKind.FUNCTION }
        val normal = rules.filter { !it.isDefault }
        val defaults = rules.filter { it.isDefault }
        val complete = rules.all { it.kind == RuleKind.SINGLE && it.suffix.isEmpty() }
        if (complete) {
            var result: Value? = null
            for (r in normal) {
                evalRuleChain(r, ctx) { _, v ->
                    if (result != null && result != v) throw RegoException.conflict(r.rule.location, "rule ${ruleName(prefix)} produced conflicting values")
                    result = v
                    true
                }
            }
            if (result == null) {
                for (d in defaults) evalRuleChain(d, ctx) { _, v -> result = v; false }
            }
            return result
        }
        val builder = DocBuilder(ruleName(prefix))
        if (rules.any { it.kind == RuleKind.MULTI && it.suffix.isEmpty() }) builder.markSet()
        else builder.markObject()
        for (r in normal) {
            evalRuleChain(r, ctx) { path, v ->
                if (r.kind == RuleKind.MULTI) builder.add(path, v) else builder.put(path, v)
                true
            }
        }
        if (builder.isEmpty()) {
            for (d in defaults) {
                var dv: Value? = null
                evalRuleChain(d, ctx) { path, v -> if (path.isEmpty()) dv = v else builder.put(path, v); false }
                if (dv != null) return dv
            }
        }
        return builder.tree()
    }

    /**
     * Evaluates a rule and its else chain, calling [emit] with the evaluated head suffix and value
     * (the member, for `contains` rules) for each solution.
     */
    private fun evalRuleChain(r: CompiledRule, ctx: Ctx, emit: (List<Value>, Value) -> Boolean) {
        fun emitHead(head: Head, env: Env) = evalList(r.suffix, ctx, env) { path ->
            val valueTerm = if (r.kind == RuleKind.MULTI) head.key!! else head.value ?: Scalar(Bool.TRUE)
            evalTerm(valueTerm, ctx, env) { v -> emit(path, v) }
        }
        if (r.rule is Rule.Default) { emitHead(r.rule.head, Env()); return }
        for (rule in r.elseChain) {
            var any = false
            val env = Env()
            evalBody(rule.body, 0, ctx, env) { any = true; emitHead(rule.head, env) }
            if (any) return
        }
    }

    /** Builds a nested object/set document out of partial rule solutions. */
    private class DocBuilder(val name: String) {
        private var isSet = false
        private val root = LinkedHashMap<Value, Any>() // Value -> Value | LinkedHashMap | MutableSet
        private val setRoot = LinkedHashSet<Value>()
        private var empty = true

        fun markSet() { isSet = true }
        fun markObject() { isSet = false }
        fun isEmpty() = empty

        @Suppress("UNCHECKED_CAST")
        fun put(path: List<Value>, v: Value) {
            empty = false
            var m = root
            for (i in 0 until path.size - 1) {
                val existing = m[path[i]]
                m = when (existing) {
                    null -> LinkedHashMap<Value, Any>().also { m[path[i]] = it }
                    is LinkedHashMap<*, *> -> existing as LinkedHashMap<Value, Any>
                    else -> throw RegoException.conflict(null, "rule $name produced conflicting values")
                }
            }
            val last = path.last()
            val prev = m[last]
            if (prev == null) m[last] = v
            else if (prev != v) throw RegoException.conflict(null, if (path.size == 1) "object keys must be unique" else "rule $name produced conflicting values")
        }

        @Suppress("UNCHECKED_CAST")
        fun add(path: List<Value>, member: Value) {
            empty = false
            if (path.isEmpty()) { setRoot += member; return }
            var m = root
            for (i in 0 until path.size - 1) {
                m = m.getOrPut(path[i]) { LinkedHashMap<Value, Any>() } as? LinkedHashMap<Value, Any>
                    ?: throw RegoException.conflict(null, "rule $name produced conflicting values")
            }
            val s = m.getOrPut(path.last()) { LinkedHashSet<Value>() } as? MutableSet<Value>
                ?: throw RegoException.conflict(null, "rule $name produced conflicting values")
            s += member
        }

        fun tree(): Any = if (isSet) setRoot else root

        @Suppress("UNCHECKED_CAST")
        private fun freeze(x: Any): Value = when (x) {
            is Value -> x
            is LinkedHashMap<*, *> -> Obj((x as Map<Value, Any>).map { (key, v) -> key to freeze(v) })
            is Set<*> -> SetV(x as Set<Value>)
            else -> error("unexpected $x")
        }
    }

    // ================================================================== calls

    private fun arityOf(name: String): Int? {
        if (name.startsWith("data.")) {
            val node = root.find(name.removePrefix("data.").split('.'))
            node?.rules?.firstOrNull { it.kind == RuleKind.FUNCTION }?.let { return it.arity }
        }
        return builtins[name]?.arity
    }

    /** Evaluates the first [arity] args of [call] and calls the function, passing its result to [k]. */
    private fun evalCall(call: Call, arity: Int, ctx: Ctx, env: Env, k: KV): Boolean {
        val name = call.opName
        if (name == "print") {
            // print never fails; undefined args print as <undefined>
            return k(Bool.TRUE)
        }
        val args = if (call.args.size > arity) call.args.subList(0, arity) else call.args
        return evalList(args, ctx, env) { values -> invoke(name, values, call, ctx, k) }
    }

    private fun invoke(name: String, args: List<Value>, call: Call?, ctx: Ctx, k: KV): Boolean {
        when (val o = ctx.funcOverrides[name]) {
            is FuncOverride.Constant -> return k(o.value)
            is FuncOverride.Function -> if (o.name != name) {
                val inner = Ctx(ctx.input, ctx.dataOverrides, emptyMap(), ctx.shared)
                return invoke(o.name, args, call, inner, k)
            }
            null -> {}
        }
        if (name.startsWith("data.")) {
            val path = name.removePrefix("data.").split('.')
            val node = root.find(path)
            if (node != null && node.rules.any { it.kind == RuleKind.FUNCTION }) {
                val v = callFunction(path, node, args, ctx) ?: return true
                return k(v)
            }
        }
        val builtin = builtins[name] ?: throw RegoException(RegoException.TYPE, "undefined function $name", call?.location)
        val results: List<Value> = try {
            builtin.impl(ctx.shared.builtinContext, args)
        } catch (e: BuiltinHalt) {
            throw e.error
        } catch (e: RegoException) {
            throw e
        } catch (e: BuiltinException) {
            if (ctx.shared.strict) {
                throw RegoException(if (e.isTypeError) RegoException.EVAL_TYPE else RegoException.BUILTIN, "$name: ${e.message}", call?.location)
            }
            return true
        } catch (e: ArithmeticException) {
            if (ctx.shared.strict) throw RegoException(RegoException.BUILTIN, "$name: ${e.message}", call?.location)
            return true
        }
        for (r in results) if (!k(r)) return false
        return true
    }

    private fun callFunction(path: List<String>, node: RuleNode, args: List<Value>, ctx: Ctx): Value? {
        val key = path to args
        ctx.fnCache[key]?.let { return if (it === Undefined) null else it as Value }
        val rules = node.rules.filter { it.kind == RuleKind.FUNCTION }
        var result: Value? = null
        val fname = "data." + path.joinToString(".")
        for (r in rules.filter { !it.isDefault }) {
            for (rule in r.elseChain) {
                var any = false
                val env = Env()
                unifyArgs(rule.head.args!!, args, 0, ctx, env) {
                    evalBody(rule.body, 0, ctx, env) {
                        any = true
                        evalTerm(rule.head.value ?: Scalar(Bool.TRUE), ctx, env) { v ->
                            if (result != null && result != v)
                                throw RegoException.conflict(r.rule.location, "function $fname produced conflicting values for the same inputs")
                            result = v
                            true
                        }
                    }
                }
                if (any) break
            }
        }
        if (result == null) {
            rules.firstOrNull { it.isDefault }?.let { d ->
                evalTerm(d.rule.head.value ?: Scalar(Bool.TRUE), ctx, Env()) { result = it; false }
            }
        }
        ctx.fnCache[key] = result ?: Undefined
        return result
    }

    private fun unifyArgs(terms: List<Term>, args: List<Value>, i: Int, ctx: Ctx, env: Env, k: K): Boolean {
        if (i == terms.size) return k()
        return unifyValue(terms[i], args[i], ctx, env) { unifyArgs(terms, args, i + 1, ctx, env, k) }
    }

    // ================================================================== unification

    /** Whether [t] can be evaluated to values now (unbound vars only in ref paths). */
    private fun canEval(t: Term, env: Env): Boolean = when (t) {
        is Scalar -> true
        is Var -> env.isBound(t.name) || t.name == "input" || t.name == "data"
        is Ref -> when (val h = t.head) {
            is Var -> env.isBound(h.name) || h.name == "input" || h.name == "data"
            else -> canEval(h, env)
        }
        is ArrayTerm -> t.items.all { canEval(it, env) }
        is SetTerm -> t.items.all { canEval(it, env) }
        is ObjectTerm -> t.entries.all { canEval(it.first, env) && canEval(it.second, env) }
        is Call -> t.args.all { canEval(it, env) }
        is ArrayCompr, is SetCompr, is ObjectCompr, is TemplateString -> true
    }

    private fun unify(a: Term, b: Term, ctx: Ctx, env: Env, k: K): Boolean {
        if (a is ArrayTerm && b is ArrayTerm && !(canEval(a, env) && canEval(b, env))) {
            if (a.items.size != b.items.size) return true
            return unifyPairs(a.items.zip(b.items), ctx, env, k)
        }
        if (a is ObjectTerm && b is ObjectTerm && !(canEval(a, env) && canEval(b, env))) {
            if (a.entries.size != b.entries.size) return true
            return evalList(a.entries.map { it.first }, ctx, env) { ak ->
                evalList(b.entries.map { it.first }, ctx, env) { bk ->
                    val bm = bk.zip(b.entries.map { it.second }).toMap()
                    if (bm.size != ak.size || ak.any { it !in bm }) true
                    else unifyPairs(ak.mapIndexed { i, key -> a.entries[i].second to bm[key]!! }, ctx, env, k)
                }
            }
        }
        if (canEval(a, env)) return evalTerm(a, ctx, env) { v -> unifyValue(b, v, ctx, env, k) }
        if (canEval(b, env)) return evalTerm(b, ctx, env) { v -> unifyValue(a, v, ctx, env, k) }
        throw RegoException(RegoException.UNSAFE_VAR, "cannot unify ${a} with ${b}")
    }

    private fun unifyPairs(pairs: List<Pair<Term, Term>>, ctx: Ctx, env: Env, k: K): Boolean {
        if (pairs.isEmpty()) return k()
        val idx = pairs.indexOfFirst { (x, y) -> canEval(x, env) || canEval(y, env) }.let { if (it < 0) 0 else it }
        val (x, y) = pairs[idx]
        val rest = pairs.filterIndexed { i, _ -> i != idx }
        return unify(x, y, ctx, env) { unifyPairs(rest, ctx, env, k) }
    }

    /** Pattern-matches [t] against [v], binding unbound vars. */
    internal fun unifyValue(t: Term, v: Value, ctx: Ctx, env: Env, k: K): Boolean = when (t) {
        is Var -> {
            val cur = env[t.name]
            when {
                cur != null -> if (cur == v) k() else true
                t.name == "input" || t.name == "data" -> evalTerm(t, ctx, env) { if (it == v) k() else true }
                else -> {
                    val m = env.mark()
                    env.bind(t.name, v)
                    val r = k()
                    env.undo(m)
                    r
                }
            }
        }
        is Scalar -> if (t.value == v) k() else true
        is ArrayTerm -> if (v is Arr && v.size == t.items.size) unifyItems(t.items, v.items, 0, ctx, env, k) else true
        is ObjectTerm -> if (v is Obj && v.size == t.entries.size) {
            evalList(t.entries.map { it.first }, ctx, env) { keys ->
                if (keys.toSet().size != keys.size) true
                else {
                    val vals = keys.map { v[it] }
                    if (vals.any { it == null }) true
                    else unifyItems(t.entries.map { it.second }, vals.map { it!! }, 0, ctx, env, k)
                }
            }
        } else true
        else -> evalTerm(t, ctx, env) { tv -> if (tv == v) k() else true }
    }

    private fun unifyItems(terms: List<Term>, values: List<Value>, i: Int, ctx: Ctx, env: Env, k: K): Boolean {
        if (i == terms.size) return k()
        return unifyValue(terms[i], values[i], ctx, env) { unifyItems(terms, values, i + 1, ctx, env, k) }
    }

    // ================================================================== helpers

    companion object {
        internal fun index(v: Value, key: Value): Value? = when (v) {
            is Arr -> (key as? Num)?.toIntOrNull()?.let { if (it >= 0 && it < v.size) v[it] else null }
            is Obj -> v[key]
            is SetV -> if (key in v) key else null
            else -> null
        }

        internal fun indexPath(v: Value?, path: List<Value>): Value? {
            var cur = v
            for (p in path) cur = index(cur ?: return null, p)
            return cur
        }

        internal fun setPath(v: Value?, path: List<Value>, value: Value): Value {
            if (path.isEmpty()) return value
            val obj = v as? Obj ?: Obj.EMPTY
            return obj.with(path[0], setPath(obj[path[0]], path.subList(1, path.size), value))
        }
    }
}

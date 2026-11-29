package rego4k.eval

import rego4k.*
import rego4k.ast.*
import rego4k.ast.term.*
import rego4k.compile.CompiledRule
import rego4k.compile.RuleNode

// Rule values: complete, partial and default rules, and the `else` chain.

internal fun Evaluator.ruleValue(node: RuleNode, prefix: List<Value>, ctx: Ctx): Any? {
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

internal fun Evaluator.ruleName(prefix: List<Value>) = "data." + prefix.joinToString(".") { (it as Str).value }

internal fun Evaluator.computeRuleValue(node: RuleNode, prefix: List<Value>, ctx: Ctx): Any? {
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
 * Evaluates a rule and its `else` chain. For each solution, calls [emit] with the evaluated head suffix
 * and value. For a `contains` rule, the value is the member.
 */
internal fun Evaluator.evalRuleChain(r: CompiledRule, ctx: Ctx, emit: (List<Value>, Value) -> Boolean) {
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

/** Builds a nested object or set document from partial rule solutions. */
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

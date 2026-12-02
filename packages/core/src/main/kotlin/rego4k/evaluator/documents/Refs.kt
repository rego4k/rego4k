package rego4k.evaluator.documents

import rego4k.ast.terms.*
import rego4k.compiler.compiled.RuleNode
import rego4k.errors.RegoException
import rego4k.values.*
import rego4k.evaluator.Evaluator
import rego4k.evaluator.ValueContinuation
import rego4k.evaluator.contexts.Ctx
import rego4k.evaluator.contexts.Env
import rego4k.evaluator.evalTerm
import rego4k.evaluator.knownValue
import rego4k.evaluator.unifyValue
import rego4k.evaluator.rules.evalCompleteRules
import rego4k.evaluator.rules.hasCompleteRules
import rego4k.evaluator.rules.hasValueRules
import rego4k.evaluator.rules.nodeRules
import rego4k.evaluator.rules.partialValue
import rego4k.ast.RuleKind
import rego4k.ast.sources.Location
import rego4k.evaluator.constantValue
import rego4k.evaluator.tracers.TraceEvent
import rego4k.evaluator.tracers.Tracing
import rego4k.trampolines.checkpoint

// Refs: a walk along the path of a ref, in a value, in the input, or in the data document.

/**
 * Evaluates [ref] and calls [k] for each value that it gives. A ref gives more than one value if its path has
 * a var that is not bound. Then the walk enumerates the keys.
 *
 * ```rego
 * input.users[0].name        # one value: walkPath in the input
 * input.users[i].name        # one value for each user: i is bound to each index in turn
 * data.example.roles[name]   # one value for each role: evalDataRef in the data document
 * [1, 2][_]                  # 1, then 2: the head of the ref is a term
 * ```
 */
internal suspend fun Evaluator.evalRef(ref: Ref, ctx: Ctx, env: Env, k: ValueContinuation<Value>): Boolean {
    val head = ref.head
    if (head is Var) {
        val bound = env[head.name]
        if (bound != null) return walkPath(bound, ref.path, 0, ctx, env, if (tracing == null) k else traceReads(tracing, ref.location, head.name, bound, ref.path, ctx, env, k), false)
        return evalRootRef(ref.location, head.name, ref.path, ctx, env, k)
    }
    return evalTerm(head, ctx, env) { walkPath(it, ref.path, 0, ctx, env, k, false) }
}

/**
 * Evaluates a ref at [location] whose head is the unbound var [root]: `input` or `data`. If the context has lazy
 * `with` values of [root], the read meets them first (see [evalLazyRootRef]). With a tracer, each value is a read of
 * the trace (see [traceReads]).
 */
internal suspend fun Evaluator.evalRootRef(location: Location?, root: String, path: List<Term>, ctx: Ctx, env: Env, k: ValueContinuation<Value>): Boolean {
    val read = if (tracing == null) k else traceReads(tracing, location, root, null, path, ctx, env, k)
    if (ctx.lazyOverrides.any { it.root == root }) return evalLazyRootRef(root, path, ctx, env, read)
    return readRootRef(root, path, ctx, env, read)
}

/**
 * A continuation that gives the [TraceEvent.Read] of each value of a ref, and then calls [k]. The ref has the head var
 * [root] and the [path]. The [base] is the value of [root] if it is a local var, or null for `input` and `data`.
 */
private fun Evaluator.traceReads(tracing: Tracing, location: Location?, root: String, base: Value?, path: List<Term>, ctx: Ctx, env: Env, k: ValueContinuation<Value>) =
    ValueContinuation<Value> { value ->
        tracing.read(location, root, base, readKeys(tracing, path, ctx, env), value)
        k(value)
    }

/**
 * The keys of the ref [path] at a read, for the trace. At the read, each var of the path is bound. A key that is a
 * ref into `input` or `data` with known keys is evaluated again, with no events. It gives the same value again,
 * because a ref with known keys reads one value, and the values of rules are cached. The keys end before any other key.
 *
 * ```rego
 * input.users[i].name        # ["users", 1, "name"] at the read with i = 1
 * data.roles[input.user]     # ["roles", "bob"] with input.user = "bob"
 * ```
 */
private suspend fun Evaluator.readKeys(tracing: Tracing, path: List<Term>, ctx: Ctx, env: Env): List<Value> {
    val keys = ArrayList<Value>(path.size)
    for (p in path) {
        keys += constantValue(p, env) ?: (if (isDocumentRef(p, env)) tracing.muted { firstValue(p, ctx, env) } else null) ?: break
    }
    return keys
}

/** True if [t] is a ref into `input` or `data` whose keys are known. */
private fun isDocumentRef(t: Term, env: Env) =
    t is Ref && t.headVar?.name.let { it == "input" || it == "data" } && t.path.all { constantValue(it, env) != null }

/** The first value of [t], or null if it is undefined. */
private suspend fun Evaluator.firstValue(t: Term, ctx: Ctx, env: Env): Value? {
    var first: Value? = null
    evalTerm(t, ctx, env) { first = it; false }
    return first
}

/**
 * Reads the [path] in the document [root] of [ctx], without its lazy `with` values. Any root other than `input` and
 * `data` is a bug of the compiler, because it orders each body so that a var is bound before a term reads it.
 */
internal suspend fun Evaluator.readRootRef(root: String, path: List<Term>, ctx: Ctx, env: Env, k: ValueContinuation<Value>): Boolean {
    if (root == "data") return evalDataRef(path, this.root, emptyList(), 0, ctx, env, k)
    if (root != "input") throw RegoException(RegoException.INTERNAL, "var $root is unbound")
    val input = ctx.input ?: return true
    return walkPath(input, path, 0, ctx, env, k, false)
}

/**
 * Returns true if the ref path term [t] is a pattern: it has a var that is not bound. The walk matches a pattern
 * against each key, and does not evaluate it to one key.
 *
 * ```rego
 * input.users[i]         # i is a pattern if it is not bound
 * input.pairs[[a, 1]]    # [a, 1] is a pattern if a is not bound: it matches the keys of the form [a, 1]
 * input.users["bob"]     # "bob" is not a pattern
 * ```
 */
internal fun Evaluator.isPattern(t: Term, env: Env): Boolean = when (t) {
    is Var -> !env.isBound(t.name) && t.name != "input" && t.name != "data"
    is ArrayTerm -> t.items.any { isPattern(it, env) }
    is ObjectTerm -> t.entries.any { isPattern(it.second, env) }
    else -> false
}

/**
 * Walks [v] along [path] from index [i], and calls [k] with each value at the end of the path.
 * If a path term is a pattern, the walk tries each key of the collection. If not, it evaluates the term to a key.
 * If a key is not in the collection, the walk gives no value.
 * If [dataKeys] is true, [v] is a part of the data document. Then a number key also finds a string key. See [storeIndex].
 *
 * ```rego
 * input.users[i].name      # with input.users = [{"name": "a"}, {}]
 * # 1. `i` is a pattern. Try each index: i = 0, then i = 1.
 * # 2. "name" is not a pattern. Index each user with "name". For i = 1 there is no "name", so that branch gives nothing.
 * # k is called one time, with "a".
 * ```
 */
internal suspend fun Evaluator.walkPath(v: Value, path: List<Term>, i: Int, ctx: Ctx, env: Env, k: ValueContinuation<Value>, dataKeys: Boolean): Boolean {
    var value = v
    var j = i
    while (j < path.size) {
        val key = knownValue(path[j], env) ?: break
        value = (if (dataKeys) storeIndex(value, key) else value.index(key)) ?: return true
        j++
    }
    if (j == path.size) return k(value)
    val p = path[j]
    if (isPattern(p, env)) return walkPattern(value, path, j, ctx, env, k, dataKeys)
    return walkEvaluatedKey(value, path, j, ctx, env, k, dataKeys)
}

/**
 * The part of [walkPath] for the key at index [i] of [path] that needs an evaluation, for example `a[b[0]]`. The key can
 * be a ref with such a key too: refs nested 10000 levels deep are a deep recursion, and so are the continuations of
 * their keys. Thus the function and its continuation do a [checkpoint].
 */
private suspend fun Evaluator.walkEvaluatedKey(v: Value, path: List<Term>, i: Int, ctx: Ctx, env: Env, k: ValueContinuation<Value>, dataKeys: Boolean): Boolean {
    checkpoint()
    return evalTerm(path[i], ctx, env) { key ->
        checkpoint()
        val child = if (dataKeys) storeIndex(v, key) else v.index(key)
        if (child == null) true else walkPath(child, path, i + 1, ctx, env, k, dataKeys)
    }
}

/** The part of [walkPath] for the pattern at index [i] of [path]: the walk tries each key of [v]. */
private suspend fun Evaluator.walkPattern(v: Value, path: List<Term>, i: Int, ctx: Ctx, env: Env, k: ValueContinuation<Value>, dataKeys: Boolean): Boolean =
    forEachKeyValue(v) { key, child -> unifyValue(path[i], key, ctx, env) { walkPath(child, path, i + 1, ctx, env, k, dataKeys) } }

/**
 * Evaluates a ref into `data`, as OPA does (`evalTree`). The walk follows the rule tree and the base data together.
 * [node] is the node of the rule tree at the data path [prefix], or null if there is none, and [i] is the index of
 * the next key in [path]:
 * - At a node with value rules, the rules give the value. See [evalRules].
 * - At the end of the path, or at a path that a `with` override replaces, the value is the whole document at [prefix]
 *   (see [docValue]). The walk continues in it. Where the rule tree has no node, the walk does the same, if no `with`
 *   override of data applies. If one applies, the walk continues to the end of the path, because an override at a
 *   longer path has priority over the merged value at [prefix]. In the value of an override, a key must be equal
 *   to a key of the value, because OPA does not read the value from the data store.
 * - A key that is a pattern takes the keys of the base data first, and then the keys of the child nodes that the base
 *   data does not have, in their order.
 * - Any other key selects the child node with that key, or else the base data at that key.
 *
 * Thus the evaluator computes only the rules that the ref can select.
 *
 * ```rego
 * package example
 * roles := {"alice": "admin", "bob": "dev"}
 * limits[k] := 1 if some k in input.keys
 *
 * data.example.roles[name]
 * # The keys "example" and "roles" select child nodes. Node roles has rules, so their value gives
 * # name = "alice", then name = "bob".
 *
 * data.example[r]
 * # r is a pattern. The base data has no keys at ["example"], so r = "limits", then r = "roles".
 *
 * data.users["1"]
 * # The rule tree has no node "users": it is only in the base data. Walk docValue(["users"]) with the key "1".
 * ```
 */
internal suspend fun Evaluator.evalDataRef(path: List<Term>, node: RuleNode?, prefix: List<Value>, i: Int, ctx: Ctx, env: Env, k: ValueContinuation<Value>): Boolean {
    if (node != null && node.hasValueRules && !isOverridden(prefix, ctx)) return evalRules(path, node, prefix, i, ctx, env, k)
    if (i == path.size || isOverridden(prefix, ctx) || (node == null && ctx.dataOverrides.isEmpty())) return walkDocument(path, prefix, i, ctx, env, k)
    val p = path[i]
    if (isPattern(p, env)) return evalDataPattern(path, node, prefix, i, ctx, env, k)
    return evalTerm(p, ctx, env) { key -> evalDataRef(path, child(node, key), prefix + key, i + 1, ctx, env, k) }
}

/** The child of [node] at [key], or null if there is none. */
private fun child(node: RuleNode?, key: Value): RuleNode? = (key as? Str)?.let { node?.children?.get(it.value) }

/** Walks the whole document at [prefix] (see [docValue]) along [path] from index [i]. See [evalDataRef]. */
private suspend fun Evaluator.walkDocument(path: List<Term>, prefix: List<Value>, i: Int, ctx: Ctx, env: Env, k: ValueContinuation<Value>): Boolean {
    val v = docValue(prefix, ctx) ?: return true
    return walkPath(v, path, i, ctx, env, k, dataKeys = !isOverridden(prefix, ctx))
}

/**
 * The part of [evalDataRef] for the pattern at index [i] of [path]: it takes the keys of the base data first, and then
 * the keys of the child nodes that the base data does not have, in their order.
 */
private suspend fun Evaluator.evalDataPattern(path: List<Term>, node: RuleNode?, prefix: List<Value>, i: Int, ctx: Ctx, env: Env, k: ValueContinuation<Value>): Boolean {
    val p = path[i]
    val base = baseDoc(prefix, ctx)
    val ruleKeys = node?.children.orEmpty().keys.map { Str(it) }.filter { base?.index(it) == null }.sorted()
    val descend = ValueContinuation<Value> { key -> unifyValue(p, key, ctx, env) { evalDataRef(path, child(node, key), prefix + key, i + 1, ctx, env, k) } }
    return (base == null || forEachKeyValue(base) { key, _ -> descend(key) }) && ruleKeys.all { descend(it) }
}

/**
 * Evaluates the rest of a data ref at [node], which has value rules at the data path [prefix], as OPA does
 * (`evalVirtual`). [i] is the index of the next key in [path].
 * - Complete rules give one value (see [evalCompleteRules]). The walk continues in it.
 * - Partial rules: if the path ends or the next key is a pattern, the value of all the rules. If not, for each value of
 *   the next key, the value of the rules that can give the keys of the ref (see [partialValue]).
 * - If the base data or a `with` override has a value at [prefix] too, the value is the whole document, and the base
 *   data has priority. OPA rejects such a policy.
 *
 * ```rego
 * package example
 * roles[name] := "dev" if some name in input.devs
 * roles.bob := 1 / 0
 *
 * data.example.roles.alice      # Only the first rule can give the key "alice". The second rule is not evaluated.
 * data.example.roles[name]      # name is a pattern: all the rules are evaluated.
 * ```
 */
private suspend fun Evaluator.evalRules(path: List<Term>, node: RuleNode, prefix: List<Value>, i: Int, ctx: Ctx, env: Env, k: ValueContinuation<Value>): Boolean {
    if (baseDoc(prefix, ctx) != null) return walkDocument(path, prefix, i, ctx, env, k)
    if (node.hasCompleteRules) return evalCompleteRules(node, prefix, ctx) { walkPath(it, path, i, ctx, env, k, false) }
    val p = path.getOrNull(i)
    if (p == null || isPattern(p, env)) return walkPath(partialValue(node, prefix, emptyList(), ctx), path, i, ctx, env, k, false)
    val length = nodeRules(node).maxOf { it.ref.size + if (it.rule.kind == RuleKind.MULTI) 1 else 0 }
    return evalTerm(p, ctx, env) { key ->
        val keys = (listOf(key) + path.subList(i + 1, path.size).map { knownValue(it, env) }).take(length).dropLastWhile { it == null }
        partialValue(node, prefix, keys, ctx).index(key)?.let { walkPath(it, path, i + 1, ctx, env, k, false) } ?: true
    }
}

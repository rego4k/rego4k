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
import rego4k.evaluator.unifyValue
import rego4k.evaluator.rules.evalCompleteRules
import rego4k.evaluator.rules.hasCompleteRules
import rego4k.evaluator.rules.hasValueRules
import rego4k.evaluator.rules.nodeRules
import rego4k.evaluator.rules.partialValue
import rego4k.ast.RuleKind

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
internal fun Evaluator.evalRef(ref: Ref, ctx: Ctx, env: Env, k: ValueContinuation): Boolean {
    val head = ref.head
    if (head is Var) {
        val bound = env[head.name]
        return when {
            bound != null -> walkPath(bound, ref.path, 0, ctx, env, k)
            head.name == "input" -> !readLazy("input", ref.path.map { knownKey(it, env) }, ctx) ||
                ctx.input?.let { walkPath(it, ref.path, 0, ctx, env, k) } ?: true
            head.name == "data" -> !readLazy("data", ref.path.map { knownKey(it, env) }, ctx) ||
                evalDataRef(ref.path, root, ArrayList(), 0, ctx, env, k)
            else -> throw RegoException(RegoException.INTERNAL, "var ${head.name} is unbound")
        }
    }
    return evalTerm(head, ctx, env) { walkPath(it, ref.path, 0, ctx, env, k) }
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
internal fun Evaluator.walkPath(v: Value, path: List<Term>, i: Int, ctx: Ctx, env: Env, k: ValueContinuation, dataKeys: Boolean = false): Boolean {
    if (i == path.size) return k(v)
    val p = path[i]
    if (isPattern(p, env)) {
        return forEachKeyValue(v) { key, child -> unifyValue(p, key, ctx, env) { walkPath(child, path, i + 1, ctx, env, k, dataKeys) } }
    }
    return evalTerm(p, ctx, env) { key ->
        val child = if (dataKeys) storeIndex(v, key) else v.index(key)
        if (child == null) true else walkPath(child, path, i + 1, ctx, env, k, dataKeys)
    }
}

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
internal fun Evaluator.evalDataRef(path: List<Term>, node: RuleNode?, prefix: ArrayList<Value>, i: Int, ctx: Ctx, env: Env, k: ValueContinuation): Boolean {
    if (node != null && node.hasValueRules && !isOverridden(prefix, ctx)) return evalRules(path, node, prefix.toList(), i, ctx, env, k)
    if (i == path.size || isOverridden(prefix, ctx) || (node == null && ctx.dataOverrides.isEmpty())) {
        val v = docValue(prefix.toList(), ctx) ?: return true
        return walkPath(v, path, i, ctx, env, k, dataKeys = !isOverridden(prefix, ctx))
    }
    fun descend(key: Value): Boolean {
        prefix.add(key)
        try {
            return evalDataRef(path, (key as? Str)?.let { node?.children?.get(it.value) }, prefix, i + 1, ctx, env, k)
        } finally {
            prefix.removeAt(prefix.size - 1)
        }
    }
    val p = path[i]
    if (!isPattern(p, env)) return evalTerm(p, ctx, env) { descend(it) }
    val base = baseDoc(prefix.toList(), ctx)
    val ruleKeys = node?.children.orEmpty().keys.map { Str(it) }.filter { base?.index(it) == null }.sorted()
    return (base == null || forEachKeyValue(base) { key, _ -> unifyValue(p, key, ctx, env) { descend(key) } }) &&
        ruleKeys.all { key -> unifyValue(p, key, ctx, env) { descend(key) } }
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
private fun Evaluator.evalRules(path: List<Term>, node: RuleNode, prefix: List<Value>, i: Int, ctx: Ctx, env: Env, k: ValueContinuation): Boolean {
    if (baseDoc(prefix, ctx) != null) return docValue(prefix, ctx)?.let { walkPath(it, path, i, ctx, env, k, dataKeys = true) } ?: true
    if (node.hasCompleteRules) return evalCompleteRules(node, prefix, ctx) { walkPath(it, path, i, ctx, env, k) }
    val p = path.getOrNull(i)
    if (p == null || isPattern(p, env)) return walkPath(partialValue(node, prefix, emptyList(), ctx), path, i, ctx, env, k)
    val length = nodeRules(node).maxOf { it.ref.size + if (it.rule.kind == RuleKind.MULTI) 1 else 0 }
    return evalTerm(p, ctx, env) { key ->
        val keys = (listOf(key) + path.subList(i + 1, path.size).map { knownKey(it, env) }).take(length).dropLastWhile { it == null }
        partialValue(node, prefix, keys, ctx).index(key)?.let { walkPath(it, path, i + 1, ctx, env, k) } ?: true
    }
}

/** The value of the ref key [t] if it has one without an evaluation: a constant or a bound var. If not, null. */
private fun knownKey(t: Term, env: Env): Value? = when (t) {
    is Scalar -> t.value
    is Var -> env[t.name]
    else -> null
}

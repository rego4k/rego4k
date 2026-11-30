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
            head.name == "input" -> ctx.input?.let { walkPath(it, ref.path, 0, ctx, env, k) } ?: true
            head.name == "data" -> evalDataRef(ref.path, root, ArrayList(), 0, ctx, env, k)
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
 * Evaluates a ref into `data`. The walk follows the rule tree from [node] while it can, and adds each key to [prefix].
 * It stops at the first node that has value rules, at the end of the path, at a `with` override, or at a pattern.
 * There, it computes the whole document at [prefix] with [docValue], and walks the rest of the path in that value.
 * Thus the evaluator computes only the rules that the ref can reach.
 *
 * ```rego
 * package example
 * roles := {"alice": "admin", "bob": "dev"}
 *
 * data.example.roles[name]
 * # 1. At the root node, the key "example" names a child node. Go to that node. The prefix is ["example"].
 * # 2. At node `example`, the key "roles" names a child node. Go to it. The prefix is ["example", "roles"].
 * # 3. Node `roles` has rules. Compute docValue(["example", "roles"]) = {"alice": "admin", "bob": "dev"}.
 * # 4. walkPath walks the rest of the path, [name]. name is a pattern, so name = "alice", then name = "bob".
 *
 * data.users["1"]
 * # At the root node, "users" does not name a child node: it is only in the base data.
 * # Compute docValue(["users"]) and walk the rest of the path, ["1"], in it.
 * ```
 */
internal fun Evaluator.evalDataRef(path: List<Term>, node: RuleNode, prefix: ArrayList<Value>, i: Int, ctx: Ctx, env: Env, k: ValueContinuation): Boolean {
    if (i == path.size || node.hasValueRules || isOverridden(prefix, ctx) || isPattern(path[i], env)) {
        val v = docValue(prefix.toList(), ctx) ?: return true
        return walkPath(v, path, i, ctx, env, k, dataKeys = true)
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
            if (v == null) true else walkPath(v, path, i + 1, ctx, env, k, dataKeys = true)
        }
    }
}

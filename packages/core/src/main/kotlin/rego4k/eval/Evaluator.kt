package rego4k.eval

import rego4k.*
import rego4k.compile.CompiledPolicy
import rego4k.compile.CompiledQuery
import rego4k.compile.RuleNode
import java.util.IdentityHashMap

/** The continuation for a solution. To stop the enumeration, return false. */
internal typealias K = () -> Boolean
internal typealias KV = (Value) -> Boolean

/**
 * Evaluates compiled queries against a [CompiledPolicy], its base data and the given builtins.
 * The class holds the state. The other files of this package hold the evaluation, one file for each part:
 * `Bodies.kt`, `Terms.kt`, `Documents.kt`, `Rules.kt`, `Calls.kt` and `Unification.kt`.
 */
class Evaluator internal constructor(
    internal val policy: CompiledPolicy,
    internal val builtins: Map<String, Builtin>,
    internal val baseData: Value,
) {
    internal val root: RuleNode get() = policy.root
    /** The memo for [exists]. */
    internal val existsMemo = IdentityHashMap<RuleNode, Boolean>()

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

}

/** The value at [path] inside [v], or null if there is no value there. */
internal fun indexPath(v: Value?, path: List<Value>): Value? {
    var cur = v
    for (p in path) cur = (cur ?: return null).index(p)
    return cur
}

/** A copy of [v] with [value] at [path]. The function makes objects for the missing parts of the path. */
internal fun setPath(v: Value?, path: List<Value>, value: Value): Value {
    if (path.isEmpty()) return value
    val obj = v as? Obj ?: Obj.EMPTY
    return obj.with(path[0], setPath(obj[path[0]], path.subList(1, path.size), value))
}

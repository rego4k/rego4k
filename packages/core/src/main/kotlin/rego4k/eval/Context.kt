package rego4k.eval

import rego4k.builtin.*
import rego4k.compile.RuleNode
import java.util.IdentityHashMap
import rego4k.values.*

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

internal object Undefined

/** The evaluation context. It holds the input, the `with` overrides and the caches. A `with` creates a child context. */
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
    /** The rule nodes that the evaluator evaluates now. The evaluator uses them to find recursion. */
    val inProgress = IdentityHashMap<RuleNode, Boolean>()
}

/** The state that all contexts of one query share. */
internal class Shared(val strict: Boolean, val builtinContext: BuiltinContext)

package rego4k.evaluator.rules

import rego4k.errors.RegoException
import rego4k.values.Obj
import rego4k.values.SetV
import rego4k.values.Value
import rego4k.optins.Rego4kVolatile

/**
 * A document while a [PartialDocBuilder] builds it. It is one of these:
 * - A [Value]: a leaf that a rule makes. Other rules must not write inside it.
 * - A [LinkedHashMap] from keys to trees: the objects of ref heads and partial objects. Two rules can write in one map.
 * - A [LinkedHashSet] of values: the members of a partial set (`contains`).
 */
private typealias DocTree = Any

/**
 * Builds the value of the partial rules at the data path [prefix] from their solutions. The [prefix] gives the name of
 * the rule in the error messages (see [ruleName]). Only an error needs the name, so the builder makes it only then.
 * If [isSet] is true, the rules are `contains` rules with no suffix, and the value is a set. If not, the value is an object.
 *
 * ```rego
 * roles["alice"] := "admin"              # put(["alice"], "admin"). The value is {"alice": "admin"}
 * p[x].q := 1 if some x in ["a", "b"]    # put(["a", "q"], 1), then put(["b", "q"], 1). The value is {"a": {"q": 1}, "b": {"q": 1}}
 * s contains 1                           # add([], 1). The value is the set {1}
 * t[k] contains 1 if k := "x"            # add(["x"], 1). The value is {"x": {1}}
 * ```
 */
@Rego4kVolatile class PartialDocBuilder(private val prefix: List<Value>, private val isSet: Boolean) {
    private val root = LinkedHashMap<Value, DocTree>()
    private val setRoot = LinkedHashSet<Value>()

    /**
     * Puts the [value] at the [path] in the object. It makes objects for the missing parts of the path.
     * If the path has a different value already, or if it goes through a leaf, it is a conflict.
     * Returns false if the path has the value already.
     */
    @Suppress("UNCHECKED_CAST") // Each map in the tree is a LinkedHashMap<Value, DocTree>.
    fun put(path: List<Value>, value: Value): Boolean {
        var m = root
        for (i in 0 until path.size - 1) {
            val existing = m[path[i]]
            m = when (existing) {
                null -> LinkedHashMap<Value, DocTree>().also { m[path[i]] = it }
                is LinkedHashMap<*, *> -> existing as LinkedHashMap<Value, DocTree>
                else -> throw conflict()
            }
        }
        val last = path.last()
        val prev = m[last]
        if (prev == null) m[last] = value
        else if (prev != value) throw RegoException.conflict(null, if (path.size == 1) "object keys must be unique" else conflictMessage())
        return prev == null
    }

    /**
     * Adds the [member] to the set at the [path]. An empty path is the set of the node itself.
     * If the path goes through a leaf, or ends at something that is not a set, it is a conflict.
     * Returns false if the set has the member already.
     */
    @Suppress("UNCHECKED_CAST") // Each map in the tree is a LinkedHashMap<Value, DocTree>, and each set is a MutableSet<Value>.
    fun add(path: List<Value>, member: Value): Boolean {
        if (path.isEmpty()) return setRoot.add(member)
        var m = root
        for (i in 0 until path.size - 1) {
            m = m.getOrPut(path[i]) { LinkedHashMap<Value, DocTree>() } as? LinkedHashMap<Value, DocTree>
                ?: throw conflict()
        }
        val s = m.getOrPut(path.last()) { LinkedHashSet<Value>() } as? MutableSet<Value>
            ?: throw conflict()
        return s.add(member)
    }

    private fun conflictMessage() = "rule ${ruleName(prefix)} produced conflicting values"

    private fun conflict() = RegoException.conflict(null, conflictMessage())

    /** The value that the rules made: an empty set or object if they gave no solution. */
    fun value(): Value = if (isSet) SetV(setRoot) else freeze(root)

    /** Makes a [Value] from a [DocTree]: an [Obj] from a map, and a [SetV] from a set. */
    @Suppress("UNCHECKED_CAST") // A DocTree map always has Value keys and DocTree values, and a set always has Value members.
    private fun freeze(x: DocTree): Value = when (x) {
        is Value -> x
        is LinkedHashMap<*, *> -> Obj((x as Map<Value, DocTree>).map { (key, v) -> key to freeze(v) })
        is Set<*> -> SetV(x as Set<Value>)
        else -> error("unexpected $x")
    }
}

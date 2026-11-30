package rego4k.evaluator.documents

import rego4k.errors.RegoException
import rego4k.values.Value

/**
 * Builds the [DocTree] of the partial rules at one node from their solutions. The rule [name] is for error messages.
 * If [isSet] is true, the node has a `contains` rule with no suffix, and the tree is a set. If not, the tree is a map.
 *
 * ```rego
 * roles["alice"] := "admin"              # put(["alice"], "admin"). The tree is {"alice": "admin"}
 * p[x].q := 1 if some x in ["a", "b"]    # put(["a", "q"], 1), then put(["b", "q"], 1). The tree is {"a": {"q": 1}, "b": {"q": 1}}
 * s contains 1                           # add([], 1). The tree is the set {1}
 * t[k] contains 1 if k := "x"            # add(["x"], 1). The tree is {"x": {1}}
 * ```
 */
internal class PartialDocBuilder(private val name: String, private val isSet: Boolean) {
    private val root = LinkedHashMap<Value, DocTree>()
    private val setRoot = LinkedHashSet<Value>()
    private var empty = true

    /** Returns true if the rules gave no solution. */
    fun isEmpty() = empty

    /**
     * Puts the [value] at the [path] in the map. It makes maps for the missing parts of the path.
     * If the path has a different value already, or if it goes through a leaf, it is a conflict.
     */
    @Suppress("UNCHECKED_CAST") // Each map in the tree is a LinkedHashMap<Value, DocTree>.
    fun put(path: List<Value>, value: Value) {
        empty = false
        var m = root
        for (i in 0 until path.size - 1) {
            val existing = m[path[i]]
            m = when (existing) {
                null -> LinkedHashMap<Value, DocTree>().also { m[path[i]] = it }
                is LinkedHashMap<*, *> -> existing as LinkedHashMap<Value, DocTree>
                else -> throw RegoException.conflict(null, "rule $name produced conflicting values")
            }
        }
        val last = path.last()
        val prev = m[last]
        if (prev == null) m[last] = value
        else if (prev != value) throw RegoException.conflict(null, if (path.size == 1) "object keys must be unique" else "rule $name produced conflicting values")
    }

    /**
     * Adds the [member] to the set at the [path]. An empty path is the set of the node itself.
     * If the path goes through a leaf, or ends at something that is not a set, it is a conflict.
     */
    @Suppress("UNCHECKED_CAST") // Each map in the tree is a LinkedHashMap<Value, DocTree>, and each set is a MutableSet<Value>.
    fun add(path: List<Value>, member: Value) {
        empty = false
        if (path.isEmpty()) { setRoot += member; return }
        var m = root
        for (i in 0 until path.size - 1) {
            m = m.getOrPut(path[i]) { LinkedHashMap<Value, DocTree>() } as? LinkedHashMap<Value, DocTree>
                ?: throw RegoException.conflict(null, "rule $name produced conflicting values")
        }
        val s = m.getOrPut(path.last()) { LinkedHashSet<Value>() } as? MutableSet<Value>
            ?: throw RegoException.conflict(null, "rule $name produced conflicting values")
        s += member
    }

    fun tree(): DocTree = if (isSet) setRoot else root
}

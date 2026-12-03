package rego4k.stdlib.objects

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.builtins.*
import rego4k.values.*
import rego4k.optins.Rego4kVolatile

/**
 * The builtins `json.filter` and `json.remove`, ports of `json.go` in OPA. They keep or remove the values at a list of paths.
 * As in OPA, an array index in a path must be a string: the path `["a", 1]` does not select an element of an array.
 */
object JsonPaths {
    /** The paths of operand 2 (OPA's `getJSONPaths`). */
    @Rego4kVolatile fun parsePaths(v: Value): List<List<Value>> = when (v) {
        is Arr -> v.items.map(::parsePath)
        is SetV -> v.map(::parsePath)
        else -> throw typeError(2, v, "set", "array")
    }

    /** OPA's `parsePath`: a JSON pointer such as "a/b~1c", or an array of path segments. An empty string is the empty path. */
    @Rego4kVolatile fun parsePath(path: Value): List<Value> = when (path) {
        is Str -> if (path.value.isEmpty()) emptyList()
        else path.value.trimStart('/').split('/').map { Str(it.replace("~1", "/").replace("~0", "~")) }
        is Arr -> path.items
        else -> throw OperandTypeException("operand 2 must be one of {set, array} containing string paths or array of path segments but got ${path.typeName}")
    }

    /**
     * The paths as a tree (OPA's `pathsToObject`). A key without a subtree (null) selects the whole value at the key.
     * A path below a selected key changes nothing, and a shorter path replaces the subtree of a longer path.
     */
    private class PathTree {
        val children = LinkedHashMap<Value, PathTree?>()

        fun add(path: List<Value>) {
            if (path.isEmpty()) return
            var node = this
            for (key in path.dropLast(1)) {
                if (node.children.containsKey(key) && node.children[key] == null) return
                node = node.children.getOrPut(key) { PathTree() }!!
            }
            node.children[path.last()] = null
        }

        companion object {
            fun of(paths: List<List<Value>>) = PathTree().also { tree -> paths.forEach(tree::add) }
        }
    }

    /** The key of an array element in a [PathTree]: its index as a string. */
    private fun indexKey(i: Int) = Str(i.toString())

    /** OPA's `jsonRemove`: removes the values that [paths] selects. */
    private fun remove(v: Value, paths: PathTree): Value {
        fun removeAt(x: Value, key: Value): Value? =
            if (!paths.children.containsKey(key)) x else paths.children[key]?.let { remove(x, it) }
        return when (v) {
            is Obj -> Obj(v.entries.mapNotNull { (k, x) -> removeAt(x, k)?.let { k to it } })
            is SetV -> SetV(v.mapNotNull { removeAt(it, it) })
            is Arr -> Arr(v.items.mapIndexedNotNull { i, x -> removeAt(x, indexKey(i)) })
            else -> v
        }
    }

    /** OPA's `filterObject`: keeps only the values that [paths] selects. */
    private fun filter(v: Value, paths: PathTree?): Value {
        if (paths == null) return v
        fun has(key: Value) = paths.children.containsKey(key)
        return when (v) {
            is Obj -> Obj(v.entries.filter { has(it.key) }.map { (k, x) -> k to filter(x, paths.children[k]) })
            is SetV -> SetV(v.filter(::has).map { filter(it, paths.children[it]) })
            is Arr -> Arr(v.items.withIndex().filter { has(indexKey(it.index)) }.map { (i, x) -> filter(x, paths.children[indexKey(i)]) })
            else -> v
        }
    }

    private val pathsType = Type.anyOf(Type.arrayOf(Type.anyOf(ScalarType.STRING, Type.arrayOf(Type.ANY))), Type.setOf(Type.anyOf(ScalarType.STRING, Type.arrayOf(Type.ANY))))

    val all = listOf(
        Builtin.Pure("json.filter", Type.function("object" to Type.objectOf(Type.ANY, Type.ANY), "paths" to pathsType, result = "filtered" to Type.objectOf(Type.ANY, Type.ANY)), description = "Filters the object. For example: `json.filter({\"a\": {\"b\": \"x\", \"c\": \"y\"}}, [\"a/b\"])` will result in `{\"a\": {\"b\": \"x\"}}`). Paths are not filtered in-order and are deduplicated before being evaluated.") { args ->
            filter(args.obj(0), PathTree.of(parsePaths(args[1])))
        },
        Builtin.Pure("json.remove", Type.function("object" to Type.objectOf(Type.ANY, Type.ANY), "paths" to pathsType, result = "output" to Type.objectOf(Type.ANY, Type.ANY)), description = "Removes paths from an object. For example: `json.remove({\"a\": {\"b\": \"x\", \"c\": \"y\"}}, [\"a/b\"])` will result in `{\"a\": {\"c\": \"y\"}}`. Paths are not removed in-order and are deduplicated before being evaluated.") { args ->
            remove(args.obj(0), PathTree.of(parsePaths(args[1])))
        },
    )
}

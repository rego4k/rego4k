package rego4k.sources

import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value

/**
 * The complete document [base], with a source at each path of [mounts]. A source gets a call only for its own paths,
 * without the path of its mount. It must have a node at its root.
 */
class MountedSource(private val base: Value, private val mounts: Map<List<String>, Source>) : Source {
    private val paths = mounts.entries.associate { (path, source) -> path.map(::Str) to source }

    init {
        for (path in mounts.keys) {
            val name = path.joinToString(".")
            require(path.isNotEmpty()) { "a source must have a path below the document" }
            require(mounts.keys.none { it !== path && startsWith(it, path) }) { "a source is below the source at $name" }
            require(at(path.dropLast(1)) is Obj? && at(path) == null && path.indices.all { at(path.take(it)) is Obj? }) { "the data has a value at $name, so a source cannot be there" }
        }
    }

    override fun node(path: List<Value>): Node {
        for ((mount, source) in paths) if (startsWith(path, mount)) return source.node(path.drop(mount.size))
        val below = paths.keys.filter { startsWith(it, path) }.map { it[path.size] }
        val node = ValueSource(base).node(path)
        return if (below.isEmpty()) node else Node.Object { (node as? Node.Object)?.keys?.invoke().orEmpty() + below }
    }

    private fun at(path: List<String>): Value? = path.fold(base as Value?) { value, key -> (value as? Obj)?.get(key) }

    private fun <T> startsWith(path: List<T>, start: List<T>) = path.size >= start.size && path.subList(0, start.size) == start
}

package rego4k.stdlib.graphs

import rego4k.types.Type
import rego4k.types.ArrayType
import rego4k.builtins.*
import rego4k.values.*

/** The graph builtins: `walk`, `graph.reachable` and `graph.reachable_paths`. */
internal object Graphs {
    private fun items(v: Value): List<Value>? = when (v) {
        is Arr -> v.items
        is SetV -> v.toList()
        else -> null
    }

    private fun walk(path: List<Value>, v: Value, out: MutableList<Value>, includePath: Boolean) {
        out.add(Arr(listOf(Arr(path), v)))
        when (v) {
            is Arr -> v.items.forEachIndexed { i, x -> walk(path + Num(i), x, out, includePath) }
            is Obj -> v.entries.forEach { (k, x) -> walk(path + k, x, out, includePath) }
            is SetV -> v.forEach { x -> walk(path + x, x, out, includePath) }
            else -> {}
        }
    }

    private fun neighbours(graph: Obj, node: Value): List<Value> = when (val e = graph[node]) {
        is Arr -> e.items
        is SetV -> e.toList()
        else -> emptyList()
    }

    val all = listOf(
        Builtin.generative("walk", Type.function(Type.ANY, result = ArrayType(listOf(Type.arrayOf(Type.ANY), Type.ANY), null))) { args ->
            val out = ArrayList<Value>()
            walk(emptyList(), args[0], out, true)
            out
        },
        Builtin("graph.reachable", Type.function(Type.objectOf(Type.ANY, Type.anyOf(Type.arrayOf(Type.ANY), Type.setOf(Type.ANY))), Type.anyOf(Type.arrayOf(Type.ANY), Type.setOf(Type.ANY)), result = Type.setOf(Type.ANY))) { args ->
            val g = args.obj(0)
            val initial = items(args[1]) ?: throw typeError(2, args[1], "set", "array")
            val seen = LinkedHashSet<Value>()
            val queue = ArrayDeque(initial)
            while (queue.isNotEmpty()) {
                val n = queue.removeFirst()
                if (n !in g) continue
                if (seen.add(n)) queue.addAll(neighbours(g, n))
            }
            SetV(seen)
        },
        Builtin("graph.reachable_paths", Type.function(Type.objectOf(Type.ANY, Type.anyOf(Type.arrayOf(Type.ANY), Type.setOf(Type.ANY))), Type.anyOf(Type.arrayOf(Type.ANY), Type.setOf(Type.ANY)), result = Type.setOf(Type.arrayOf(Type.ANY)))) { args ->
            val g = args.obj(0)
            val initial = items(args[1]) ?: throw typeError(2, args[1], "set", "array")
            val paths = LinkedHashSet<Value>()
            fun dfs(n: Value, path: List<Value>) {
                if (n !in g) { if (path.isNotEmpty()) paths.add(Arr(path)); return }
                val p = path + n
                val next = neighbours(g, n).filter { it !in p }
                if (next.isEmpty()) { paths.add(Arr(p)); return }
                next.forEach { dfs(it, p) }
            }
            initial.forEach { dfs(it, emptyList()) }
            SetV(paths)
        },
    )
}

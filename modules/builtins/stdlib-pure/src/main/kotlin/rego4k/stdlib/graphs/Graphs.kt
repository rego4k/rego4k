package rego4k.stdlib.graphs

import rego4k.budgets.BudgetMeter
import rego4k.types.Type
import rego4k.types.ArrayType
import rego4k.builtins.*
import rego4k.values.*

/** The graph builtins: `walk`, `graph.reachable` and `graph.reachable_paths`. */
object Graphs {
    private fun items(v: Value): List<Value>? = when (v) {
        is Arr -> v.items
        is SetV -> v.toList()
        else -> null
    }

    private fun walk(path: List<Value>, v: Value, out: MutableList<Value>, includePath: Boolean, meter: BudgetMeter) {
        meter.spend(path.size.toLong())
        out.add(Arr(listOf(Arr(path), v)))
        when (v) {
            is Arr -> v.items.forEachIndexed { i, x -> walk(path + Num(i), x, out, includePath, meter) }
            is Obj -> v.entries.forEach { (k, x) -> walk(path + k, x, out, includePath, meter) }
            is SetV -> v.forEach { x -> walk(path + x, x, out, includePath, meter) }
            else -> {}
        }
    }

    private fun neighbours(graph: Obj, node: Value): List<Value> = when (val e = graph[node]) {
        is Arr -> e.items
        is SetV -> e.toList()
        else -> emptyList()
    }

    /**
     * OPA's `pathBuilder`: adds to [paths] each path from [path] through [node]. A path ends at a node with no edges, before
     * a node that is not in [graph], and before a node that the path [reached] already. Thus a cycle gives a path too.
     */
    private fun addPaths(graph: Obj, node: Value, path: List<Value>, reached: Set<Value>, paths: MutableSet<Value>, meter: BudgetMeter) {
        meter.spend(path.size + 1L)
        if (node !in graph) {
            paths.add(Arr(path))
            return
        }
        val nodePath = path + node
        val edges = neighbours(graph, node)
        if (edges.isEmpty()) {
            paths.add(Arr(nodePath))
            return
        }
        val nodeReached = reached + node
        for (neighbour in edges) {
            if (neighbour in nodeReached) paths.add(Arr(nodePath))
            else addPaths(graph, neighbour, nodePath, nodeReached, paths, meter)
        }
    }

    val all = listOf(
        Builtin.Pure.generative("walk", Type.function("x" to Type.ANY, result = "output" to ArrayType(listOf(Type.arrayOf(Type.ANY), Type.ANY), null)), description = "Generates `[path, value]` tuples for all nested documents of `x` (recursively).  Queries can use `walk` to traverse documents nested under `x`.") { args ->
            val out = ArrayList<Value>()
            walk(emptyList(), args[0], out, true, meter)
            out
        },
        Builtin.Pure("graph.reachable", Type.function("graph" to Type.objectOf(Type.ANY, Type.anyOf(Type.arrayOf(Type.ANY), Type.setOf(Type.ANY))), "initial" to Type.anyOf(Type.arrayOf(Type.ANY), Type.setOf(Type.ANY)), result = "output" to Type.setOf(Type.ANY)), description = "Computes the set of reachable nodes in the graph from a set of starting nodes.") { args ->
            val g = args.obj(0)
            val initial = items(args[1]) ?: throw typeError(2, args[1], "{array, set}")
            val seen = LinkedHashSet<Value>()
            val queue = ArrayDeque(initial)
            while (queue.isNotEmpty()) {
                val n = queue.removeFirst()
                if (n !in g) continue
                if (seen.add(n)) queue.addAll(neighbours(g, n))
            }
            SetV(seen)
        },
        Builtin.Pure("graph.reachable_paths", Type.function("graph" to Type.objectOf(Type.ANY, Type.anyOf(Type.arrayOf(Type.ANY), Type.setOf(Type.ANY))), "initial" to Type.anyOf(Type.arrayOf(Type.ANY), Type.setOf(Type.ANY)), result = "output" to Type.setOf(Type.arrayOf(Type.ANY))), description = "Computes the set of reachable paths in the graph from a set of starting nodes.") { args ->
            val g = args.obj(0)
            val initial = items(args[1]) ?: throw typeError(2, args[1], "{array, set}")
            val paths = LinkedHashSet<Value>()
            for (node in initial) {
                if (node !in g) continue
                val edges = neighbours(g, node)
                if (edges.isEmpty()) paths.add(Arr(listOf(node)))
                for (neighbour in edges) addPaths(g, neighbour, listOf(node), setOf(node), paths, meter)
            }
            SetV(paths)
        },
    )
}

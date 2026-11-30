package rego4k.stdlib

import rego4k.builtins.*
import rego4k.values.*

internal object Collections {
    private fun items(v: Value): List<Value>? = when (v) {
        is Arr -> v.items
        is SetV -> v.toList()
        else -> null
    }

    fun unionObjects(a: Obj, b: Obj): Obj {
        var out = a
        for ((k, bv) in b.entries) {
            val av = out[k]
            out = out.with(k, if (av is Obj && bv is Obj) unionObjects(av, bv) else bv)
        }
        return out
    }

    private fun isSubset(sup: Value, sub: Value): Boolean = when {
        sup is Obj && sub is Obj -> sub.entries.all { (k, v) ->
            val sv = sup[k] ?: return@all false
            if (sv is Obj && v is Obj) isSubset(sv, v)
            else if (sv is SetV && v is SetV) isSubset(sv, v)
            else if (sv is Arr && v is Arr) isSubset(sv, v)
            else sv == v
        }
        sup is SetV && sub is SetV -> sub.all { it in sup }
        sup is Arr && sub is Arr -> {
            // `sub` must be a contiguous slice of `sup`.
            if (sub.size == 0) true
            else (0..sup.size - sub.size).any { i -> (0 until sub.size).all { j -> sup[i + j] == sub[j] } }
        }
        sup is Arr && sub is SetV -> sub.all { it in sup.items }
        else -> false
    }

    // ------------------------------------------------------------ json.filter / json.remove paths

    /** Parses a path argument. The argument is "a/b/c" or ["a", "b", "c"]. */
    private fun parsePaths(v: Value): List<List<Value>> {
        val list = items(v) ?: throw OperandTypeException("operand 2 must be one of {set, array} but got ${v.typeName}")
        return list.map { p ->
            when (p) {
                is Str -> p.value.trimStart('/').let { s -> if (s.isEmpty()) emptyList() else s.split('/').map { Str(it.replace("~1", "/").replace("~0", "~")) } }
                is Arr -> p.items
                else -> throw OperandTypeException("operand 2 must be one of {set, array} containing string paths or array of path segments but got ${p.typeName}")
            }
        }
    }

    private class PathTree {
        val children = LinkedHashMap<Value, PathTree>()
        var terminal = false
        fun add(path: List<Value>) {
            var t = this
            for (p in path) { if (t.terminal) return; t = t.children.getOrPut(p) { PathTree() } }
            t.terminal = true
            t.children.clear()
        }
    }

    private fun keyMatches(key: Value, pk: Value): Boolean = key == pk || (pk is Str && key is Num && pk.value == key.toString())

    private fun filter(v: Value, t: PathTree): Value? {
        if (t.terminal) return v
        return when (v) {
            is Obj -> Obj(v.entries.mapNotNull { (k, x) ->
                t.children.entries.firstOrNull { keyMatches(k, it.key) }?.value?.let { ct -> filter(x, ct)?.let { k to it } }
            })
            is Arr -> Arr(v.items.mapIndexedNotNull { i, x ->
                t.children.entries.firstOrNull { keyMatches(Num(i), it.key) }?.value?.let { filter(x, it) }
            })
            is SetV -> SetV(v.mapNotNull { x -> t.children.entries.firstOrNull { keyMatches(x, it.key) }?.value?.let { filter(x, it) } })
            else -> null
        }
    }

    private fun remove(v: Value, t: PathTree): Value? {
        if (t.terminal) return null
        if (t.children.isEmpty()) return v
        return when (v) {
            is Obj -> Obj(v.entries.mapNotNull { (k, x) ->
                val ct = t.children.entries.firstOrNull { keyMatches(k, it.key) }?.value
                if (ct == null) k to x else remove(x, ct)?.let { k to it }
            })
            is Arr -> Arr(v.items.mapIndexedNotNull { i, x ->
                val ct = t.children.entries.firstOrNull { keyMatches(Num(i), it.key) }?.value
                if (ct == null) x else remove(x, ct)
            })
            is SetV -> SetV(v.mapNotNull { x ->
                val ct = t.children.entries.firstOrNull { keyMatches(x, it.key) }?.value
                if (ct == null) x else remove(x, ct)
            })
            else -> v
        }
    }

    // ------------------------------------------------------------ walk

    private fun walk(path: List<Value>, v: Value, out: MutableList<Value>, includePath: Boolean) {
        out.add(Arr(listOf(Arr(path), v)))
        when (v) {
            is Arr -> v.items.forEachIndexed { i, x -> walk(path + Num(i), x, out, includePath) }
            is Obj -> v.entries.forEach { (k, x) -> walk(path + k, x, out, includePath) }
            is SetV -> v.forEach { x -> walk(path + x, x, out, includePath) }
            else -> {}
        }
    }

    // ------------------------------------------------------------ graph

    private fun neighbours(graph: Obj, node: Value): List<Value> = when (val e = graph[node]) {
        is Arr -> e.items
        is SetV -> e.toList()
        else -> emptyList()
    }

    val all = listOf(
        Builtin("array.concat", 2) { args -> Arr(args.arr(0).items + args.arr(1).items) },
        Builtin("array.slice", 3) { args ->
            val a = args.arr(0)
            var start = args.int(1)
            var stop = args.int(2)
            if (start < 0) start = 0
            if (stop > a.size) stop = a.size
            if (start >= stop) Arr.EMPTY else Arr(a.items.subList(start, stop))
        },
        Builtin("array.reverse", 1) { args -> Arr(args.arr(0).items.reversed()) },
        Builtin("intersection", 1) { args ->
            val sets = args.set(0).map { it as? SetV ?: throw OperandTypeException("operand 1 must be set of sets but got set containing ${it.typeName}") }
            if (sets.isEmpty()) SetV.EMPTY else SetV(sets.first().filter { x -> sets.all { x in it } })
        },
        Builtin("union", 1) { args ->
            val sets = args.set(0).map { it as? SetV ?: throw OperandTypeException("operand 1 must be set of sets but got set containing ${it.typeName}") }
            SetV(sets.flatten())
        },
        Builtin("object.get", 3) { args ->
            val o = args.obj(0)
            val key = args[1]
            if (key is Arr) {
                var cur: Value? = o
                for (k in key.items) cur = cur?.index(k)
                cur ?: args[2]
            } else o[key] ?: args[2]
        },
        Builtin("object.keys", 1) { args -> SetV(args.obj(0).keys) },
        Builtin("object.remove", 2) { args ->
            val o = args.obj(0)
            val keys: Collection<Value> = when (val k = args[1]) {
                is Arr -> k.items
                is SetV -> k.toSet()
                is Obj -> k.keys
                else -> throw typeError(2, k, "object", "set", "array")
            }
            Obj(o.entries.filter { it.key !in keys }.map { it.key to it.value })
        },
        Builtin("object.filter", 2) { args ->
            val o = args.obj(0)
            val keys: Collection<Value> = when (val k = args[1]) {
                is Arr -> k.items
                is SetV -> k.toSet()
                is Obj -> k.keys
                else -> throw typeError(2, k, "object", "set", "array")
            }
            Obj(o.entries.filter { it.key in keys }.map { it.key to it.value })
        },
        Builtin("object.union", 2) { args -> unionObjects(args.obj(0), args.obj(1)) },
        Builtin("object.union_n", 1) { args ->
            val list = args.arr(0).items.map { it as? Obj ?: throw OperandTypeException("operand 1 must be array of objects but got array containing ${it.typeName}") }
            list.fold(Obj.EMPTY) { acc, o -> unionObjects(acc, o) }
        },
        Builtin("object.subset", 2) { args ->
            val sup = args[0]; val sub = args[1]
            if (sup !is Obj && sup !is SetV && sup !is Arr) throw typeError(1, sup, "object", "set", "array")
            if (sub !is Obj && sub !is SetV && sub !is Arr) throw typeError(2, sub, "object", "set", "array")
            if (sup is Obj && sub !is Obj) throw OperandTypeException("operand 2 must be object when operand 1 is object")
            Bool(isSubset(sup, sub))
        },
        Builtin("json.filter", 2) { args ->
            val o = args.obj(0)
            val t = PathTree()
            parsePaths(args[1]).forEach { t.add(it) }
            filter(o, t)
        },
        Builtin("json.remove", 2) { args ->
            val o = args.obj(0)
            val t = PathTree()
            parsePaths(args[1]).forEach { t.add(it) }
            remove(o, t)
        },
        Builtin.generative("walk", 1) { args ->
            val out = ArrayList<Value>()
            walk(emptyList(), args[0], out, true)
            out
        },
        Builtin("graph.reachable", 2) { args ->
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
        Builtin("graph.reachable_paths", 2) { args ->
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

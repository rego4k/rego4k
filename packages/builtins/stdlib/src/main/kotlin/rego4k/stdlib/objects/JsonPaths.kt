package rego4k.stdlib.objects

import rego4k.types.Type
import rego4k.builtins.*
import rego4k.values.*

/** The builtins `json.filter` and `json.remove`. They keep or remove the values at a list of paths. */
internal object JsonPaths {
    /** Parses a path argument. The argument is "a/b/c" or ["a", "b", "c"]. */
    private fun parsePaths(v: Value): List<List<Value>> {
        val list = when (v) {
            is Arr -> v.items
            is SetV -> v.toList()
            else -> throw OperandTypeException("operand 2 must be one of {set, array} but got ${v.typeName}")
        }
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

    val all = listOf(
        Builtin("json.filter", Type.function(Type.objectOf(Type.ANY, Type.ANY), Type.anyOf(Type.arrayOf(Type.anyOf(Type.STRING, Type.arrayOf(Type.ANY))), Type.setOf(Type.anyOf(Type.STRING, Type.arrayOf(Type.ANY)))), result = Type.objectOf(Type.ANY, Type.ANY))) { args ->
            val o = args.obj(0)
            val t = PathTree()
            parsePaths(args[1]).forEach { t.add(it) }
            filter(o, t)
        },
        Builtin("json.remove", Type.function(Type.objectOf(Type.ANY, Type.ANY), Type.anyOf(Type.arrayOf(Type.anyOf(Type.STRING, Type.arrayOf(Type.ANY))), Type.setOf(Type.anyOf(Type.STRING, Type.arrayOf(Type.ANY)))), result = Type.objectOf(Type.ANY, Type.ANY))) { args ->
            val o = args.obj(0)
            val t = PathTree()
            parsePaths(args[1]).forEach { t.add(it) }
            remove(o, t)
        },
    )
}

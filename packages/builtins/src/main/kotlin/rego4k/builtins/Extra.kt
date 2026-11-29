package rego4k.builtins

import rego4k.encoding.*
import rego4k.*
import java.math.BigDecimal
import java.math.BigInteger

/** RFC 6902 JSON Patch for Rego values. Sets can be containers. */
internal object JsonPatch {
    class PatchError(msg: String) : Exception(msg)

    private fun parsePath(v: Value?): List<String> = when (v) {
        is Str -> {
            val s = v.value
            if (s.isEmpty()) emptyList()
            else s.removePrefix("/").split('/').map { it.replace("~1", "/").replace("~0", "~") }
        }
        is Arr -> v.items.map { (it as? Str)?.value ?: it.toString() }
        else -> throw PatchError("missing path")
    }

    private fun arrIndex(seg: String, size: Int, allowEnd: Boolean): Int {
        if (allowEnd && seg == "-") return size
        if (seg.isEmpty() || !seg.all { it in '0'..'9' } || (seg.length > 1 && seg[0] == '0')) throw PatchError("invalid index $seg")
        val i = seg.toBigInteger()
        if (i > BigInteger.valueOf((if (allowEnd) size else size - 1).toLong())) throw PatchError("index out of range")
        return i.toInt()
    }

    private fun child(v: Value, seg: String): Value? = when (v) {
        is Obj -> v[Str(seg)]
        is Arr -> try { v[arrIndex(seg, v.size, false)] } catch (e: PatchError) { null }
        is SetV -> v.firstOrNull { (it is Str && it.value == seg) || it.toString() == seg }
        else -> null
    }

    fun get(doc: Value, path: List<String>): Value? {
        var cur: Value? = doc
        for (seg in path) cur = cur?.let { child(it, seg) }
        return cur
    }

    /** Applies [f] to the parent container of [path]. Replaces the container with the result. */
    private fun update(doc: Value, path: List<String>, f: (Value, String) -> Value): Value {
        if (path.size == 1) return f(doc, path[0])
        val seg = path[0]
        val c = child(doc, seg) ?: throw PatchError("path does not exist")
        val updated = update(c, path.subList(1, path.size), f)
        return when (doc) {
            is Obj -> doc.with(Str(seg), updated)
            is Arr -> Arr(doc.items.toMutableList().also { it[arrIndex(seg, doc.size, false)] = updated })
            is SetV -> SetV(doc.filter { it != c } + updated)
            else -> throw PatchError("path does not exist")
        }
    }

    private fun add(doc: Value, path: List<String>, value: Value): Value {
        if (path.isEmpty()) return value
        return update(doc, path) { parent, seg ->
            when (parent) {
                is Obj -> parent.with(Str(seg), value)
                is Arr -> Arr(parent.items.toMutableList().also { it.add(arrIndex(seg, parent.size, true), value) })
                is SetV -> {
                    if (!((value is Str && value.value == seg) || value.toString() == seg)) throw PatchError("set key must match value")
                    SetV(parent + value)
                }
                else -> throw PatchError("path does not exist")
            }
        }
    }

    private fun remove(doc: Value, path: List<String>): Value {
        if (path.isEmpty()) throw PatchError("cannot remove root")
        return update(doc, path) { parent, seg ->
            when (parent) {
                is Obj -> if (Str(seg) in parent) parent.without(Str(seg)) else throw PatchError("path does not exist")
                is Arr -> Arr(parent.items.toMutableList().also { it.removeAt(arrIndex(seg, parent.size, false)) })
                is SetV -> { val c = child(parent, seg) ?: throw PatchError("path does not exist"); SetV(parent.filter { it != c }) }
                else -> throw PatchError("path does not exist")
            }
        }
    }

    fun apply(doc0: Value, patches: List<Value>): Value {
        var doc = doc0
        for (p in patches) {
            val op = (p as? Obj)?.get("op") as? Str ?: throw PatchError("missing op")
            val path = parsePath(p["path"])
            doc = when (op.value) {
                "add" -> add(doc, path, p["value"] ?: throw PatchError("missing value"))
                "remove" -> remove(doc, path)
                "replace" -> replace(doc, path, p["value"] ?: throw PatchError("missing value"))
                "move" -> {
                    val from = parsePath(p["from"])
                    if (path.size > from.size && path.subList(0, from.size) == from) throw PatchError("cannot move into child")
                    val v = get(doc, from) ?: throw PatchError("from does not exist")
                    add(remove(doc, from), path, v)
                }
                "copy" -> add(doc, path, get(doc, parsePath(p["from"])) ?: throw PatchError("from does not exist"))
                "test" -> { if (get(doc, path) != (p["value"] ?: throw PatchError("missing value"))) throw PatchError("test failed"); doc }
                else -> throw PatchError("unknown op ${op.value}")
            }
        }
        return doc
    }

    /** Sets an existing member in place. Unlike [add], it overwrites array elements and does not insert them. */
    private fun replace(doc: Value, path: List<String>, value: Value): Value {
        if (get(doc, path) == null) throw PatchError("path does not exist")
        if (path.isEmpty()) return value
        return update(doc, path) { parent, seg ->
            when (parent) {
                is Obj -> parent.with(Str(seg), value)
                is Arr -> Arr(parent.items.toMutableList().also { it[arrIndex(seg, parent.size, false)] = value })
                is SetV -> { val c = child(parent, seg); SetV(parent.filter { it != c } + value) }
                else -> throw PatchError("path does not exist")
            }
        }
    }
}

internal object Extra {
    val all = listOf(
        b("strings.split_n", 3) { args ->
            val s = args.str(0)
            val d = args.str(1)
            val n = args.int(2)
            val parts = if (d.isEmpty()) s.cps().map { String(Character.toChars(it)) } else s.split(d)
            val sel = when {
                n == 0 -> emptyList()
                n > 0 -> parts.take(n)
                else -> parts.takeLast(-n)
            }
            Arr(sel.map { Str(it) })
        },
        b("array.flatten", 1) { args ->
            Arr(args.arr(0).items.flatMap { if (it is Arr) it.items else listOf(it) })
        },
        b("json.pointer_escape", 1) { args -> Str(args.str(0).replace("~", "~0").replace("/", "~1")) },
        b("json.patch", 2) { args ->
            val patches = args.arr(1).items
            try { JsonPatch.apply(args[0], patches) } catch (e: JsonPatch.PatchError) { throw err(e.message ?: "invalid patch") }
        },
        b("yaml.unmarshal", 1) { args -> Yaml.parse(args.str(0)) },
        b("yaml.marshal", 1) { args -> Str(Yaml.dump(args[0])) },
        b("yaml.is_valid", 1) { args ->
            val s = args[0] as? Str ?: return@b Bool.FALSE
            Bool(try { Yaml.parse(s.value); true } catch (e: Exception) { false })
        },
        b("rand.intn", 2) { args ->
            val key = args.str(0)
            val n = args.int(1)
            memo.getOrPut(Triple("rand.intn", key, n)) {
                Num(if (n == 0) 0 else java.util.concurrent.ThreadLocalRandom.current().nextInt(Math.abs(n)))
            }
        },
        b("test.sleep", 1) { args ->
            val ns = GoTime.parseDuration(args.str(0))
            Thread.sleep(ns.toLong() / 1_000_000)
            Null
        },
    )

}

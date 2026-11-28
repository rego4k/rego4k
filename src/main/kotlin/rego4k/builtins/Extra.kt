package rego4k.builtins

import org.snakeyaml.engine.v2.api.Dump
import org.snakeyaml.engine.v2.api.DumpSettings
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings
import org.snakeyaml.engine.v2.common.FlowStyle
import rego4k.*
import rego4k.eval.Evaluator
import java.math.BigDecimal
import java.math.BigInteger

/** RFC 6902 JSON Patch over Rego values (sets supported as containers). */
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

    /** Applies [f] to the parent container of [path], replacing it with the result. */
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
                "replace" -> { if (get(doc, path) == null) throw PatchError("path does not exist"); add(remove0(doc, path), path, p["value"] ?: throw PatchError("missing value"), replace = true, original = doc) }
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

    private fun remove0(doc: Value, path: List<String>) = doc

    /** replace: set an existing member in place (array elements are replaced, not inserted). */
    private fun add(doc: Value, path: List<String>, value: Value, replace: Boolean, original: Value): Value {
        if (path.isEmpty()) return value
        return update(original, path) { parent, seg ->
            when (parent) {
                is Obj -> parent.with(Str(seg), value)
                is Arr -> Arr(parent.items.toMutableList().also { it[arrIndex(seg, parent.size, false)] = value })
                is SetV -> { val c = child(parent, seg); SetV(parent.filter { it != c } + value) }
                else -> throw PatchError("path does not exist")
            }
        }
    }
}

internal object Yaml {
    fun toValue(o: Any?): Value = when (o) {
        null -> Null
        is Boolean -> Bool(o)
        is Int -> Num(o)
        is Long -> Num(o)
        is BigInteger -> Num(o)
        is Double -> if (o.isNaN() || o.isInfinite()) throw err("yaml: unsupported number") else Num(BigDecimal(o.toString()))
        is Float -> Num(BigDecimal(o.toString()))
        is String -> Str(o)
        is List<*> -> Arr(o.map { toValue(it) })
        is Set<*> -> Arr(o.map { toValue(it) })
        is Map<*, *> -> Obj(o.map { (k, v) -> Str(k?.toString() ?: "null") to toValue(v) })
        is ByteArray -> Str(String(o))
        else -> Str(o.toString())
    }

    fun fromValue(v: Value): Any? = when (v) {
        is Null -> null
        is Bool -> v.value
        is Num -> v.toBigIntegerOrNull()?.let { if (it.bitLength() < 63) it.toLong() else it } ?: v.value.toDouble()
        is Str -> v.value
        is Arr -> v.items.map { fromValue(it) }
        is SetV -> v.map { fromValue(it) }
        is Obj -> LinkedHashMap<String, Any?>().apply {
            v.entries.sortedWith { a, b -> Str.compareCodePoints(rego4k.builtins.JsonWriter.keyString(a.key), rego4k.builtins.JsonWriter.keyString(b.key)) }
                .forEach { (k, x) -> put(rego4k.builtins.JsonWriter.keyString(k), fromValue(x)) }
        }
    }

    fun parse(s: String): Value = try {
        // like Go's yaml.Unmarshal: the first document, but all must be well-formed
        toValue(Load(LoadSettings.builder().build()).loadAllFromString(s).toList().firstOrNull())
    } catch (e: org.snakeyaml.engine.v2.exceptions.MarkedYamlEngineException) {
        val line = (e.problemMark.orElse(null)?.line ?: 0) + 1
        throw err("yaml: line $line: did not find expected ${if (e.message?.contains("',' or ']'") == true) "',' or ']'" else "node content"}")
    } catch (e: org.snakeyaml.engine.v2.exceptions.YamlEngineException) {
        throw err("yaml: ${e.message}")
    }

    fun dump(v: Value): String =
        Dump(DumpSettings.builder().setDefaultFlowStyle(FlowStyle.BLOCK).build()).dumpToString(fromValue(v))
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

    @Suppress("unused")
    private fun idx(v: Value, k: Value) = Evaluator.index(v, k)
}

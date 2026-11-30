package rego4k.yaml

import org.snakeyaml.engine.v2.api.Dump
import org.snakeyaml.engine.v2.api.DumpSettings
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings
import org.snakeyaml.engine.v2.common.FlowStyle
import rego4k.builtins.*
import rego4k.encodings.JsonWriter
import java.math.BigDecimal
import java.math.BigInteger
import rego4k.values.*

/** YAML text and [Value]s, with snakeyaml. The results and the error messages are the same as Go's YAML library in OPA. */
internal object Yaml {
    fun toValue(o: Any?): Value = when (o) {
        null -> Null
        is Boolean -> Bool(o)
        is Int -> Num(o)
        is Long -> Num(o)
        is BigInteger -> Num(o)
        is Double -> if (o.isNaN() || o.isInfinite()) throw BuiltinException("yaml: unsupported number") else Num(BigDecimal(o.toString()))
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
            v.entries.sortedWith { a, b -> Str.compareCodePoints(JsonWriter.keyString(a.key), JsonWriter.keyString(b.key)) }
                .forEach { (k, x) -> put(JsonWriter.keyString(k), fromValue(x)) }
        }
    }

    fun parse(s: String): Value = try {
        // This is the same as Go's `yaml.Unmarshal`. It uses the first document, but all documents must be well-formed.
        toValue(Load(LoadSettings.builder().build()).loadAllFromString(s).toList().firstOrNull())
    } catch (e: org.snakeyaml.engine.v2.exceptions.MarkedYamlEngineException) {
        val line = (e.problemMark.orElse(null)?.line ?: 0) + 1
        throw BuiltinException("yaml: line $line: did not find expected ${if (e.message?.contains("',' or ']'") == true) "',' or ']'" else "node content"}")
    } catch (e: org.snakeyaml.engine.v2.exceptions.YamlEngineException) {
        throw BuiltinException("yaml: ${e.message}")
    }

    fun dump(v: Value): String =
        Dump(DumpSettings.builder().setDefaultFlowStyle(FlowStyle.BLOCK).build()).dumpToString(fromValue(v))
}

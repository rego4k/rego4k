package rego4k.yaml

import org.snakeyaml.engine.v2.api.Dump
import org.snakeyaml.engine.v2.api.DumpSettings
import org.snakeyaml.engine.v2.common.FlowStyle
import rego4k.encodings.JsonWriter
import rego4k.values.*

/** YAML text from [Value]s, with snakeyaml. */
internal object Yaml {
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

    fun dump(v: Value): String =
        Dump(DumpSettings.builder().setDefaultFlowStyle(FlowStyle.BLOCK).build()).dumpToString(fromValue(v))
}

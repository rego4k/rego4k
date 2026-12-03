package rego4k

import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings
import rego4k.values.*
import java.io.File
import java.math.BigDecimal
import java.math.BigInteger

// The cases of OPA's YAML suite, for the tests that run them.

/** The directory of OPA's suite. The task `fetchOpaTests` extracts it. */
val OPA_TESTS = File(System.getProperty("opa.tests.dir") ?: "build/opa-tests/v1.23.0")

/** The cases of the YAML file [f]. Each case has the id `<directory>/<file>#<index>` in `__id`. */
@Suppress("UNCHECKED_CAST")
fun loadCases(f: File): List<Map<String, Any?>> {
    val doc = Load(LoadSettings.builder().build()).loadFromString(f.readText()) as Map<String, Any?>
    return ((doc["cases"] as List<Map<String, Any?>>?) ?: emptyList()).mapIndexed { i, c -> c + ("__id" to "${f.parentFile.name}/${f.name}#$i") }
}

/** The YAML value [o] of a case as a value. */
fun toValue(o: Any?): Value = when (o) {
    null -> Null
    is Boolean -> Bool(o)
    is Int -> Num(o)
    is Long -> Num(o)
    is BigInteger -> Num(o)
    is Double -> Num(BigDecimal(o.toString()))
    is Float -> Num(BigDecimal(o.toString()))
    is String -> Str(rego4k.encodings.JsonReader.sanitize(o))
    is List<*> -> Arr(o.map { toValue(it) })
    is Map<*, *> -> Obj(o.map { (k, v) -> Str(k.toString()) to toValue(v) })
    else -> throw IllegalArgumentException("unsupported YAML value ${o.javaClass}")
}

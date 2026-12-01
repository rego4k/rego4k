package rego4k.fuzz.generation.builtins

import rego4k.encodings.JsonReader
import rego4k.types.AnyType
import rego4k.types.ArrayType
import rego4k.types.ObjectType
import rego4k.types.ScalarType
import rego4k.types.SetType
import rego4k.types.Type
import rego4k.values.Arr
import rego4k.values.Bool
import rego4k.values.Obj
import rego4k.values.Str
import java.io.File
import java.util.concurrent.TimeUnit

/** A builtin function: the types of its [args] and of its [result]. */
data class BuiltinSignature(val name: String, val args: List<Type>, val result: Type)

/**
 * Returns the builtins that the generator calls: each builtin of `opa capabilities --current`, except the builtins of
 * [EXCLUDED] and the deprecated builtins. rego4k does not have the deprecated builtins on purpose (see "Gaps" in
 * `README.md`), so a call of one of them is not a difference to find. The types come from OPA, so they are the types that the type checker of OPA uses.
 */
fun capabilities(opa: File): List<BuiltinSignature> {
    val process = ProcessBuilder(opa.absolutePath, "capabilities", "--current").redirectErrorStream(true).start()
    val text = process.inputStream.bufferedReader().readText()
    check(process.waitFor(30, TimeUnit.SECONDS) && process.exitValue() == 0) { "opa capabilities failed: $text" }
    return ((JsonReader.parse(text) as Obj)["builtins"] as Arr).items.map { it as Obj }
        .filter { b -> b["deprecated"] != Bool.TRUE && EXCLUDED.keys.none { (b["name"] as Str).value.startsWith(it) } }
        .map { b ->
            val decl = b["decl"] as Obj
            val args = ((decl["args"] as Arr?)?.items ?: emptyList()).map(::type)
            BuiltinSignature((b["name"] as Str).value, args, type(decl["result"]!!))
        }
}

/** The builtins that the generator does not call, or the start of their names, and the reasons. */
private val EXCLUDED = mapOf(
    "http.send" to "It needs the network.",
    "net.lookup_ip_addr" to "It needs the network.",
    "time.now_ns" to "Its result depends on the clock.",
    "crypto.x509.parse_and_verify_certificates" to "It verifies the certificates at the time of the clock.",
    "rand.intn" to "Its result is random.",
    "uuid.rfc4122" to "Its result is random.",
    "opa.runtime" to "Its result depends on the OPA process.",
    "print" to "The OPA server removes the calls of print.",
    "assign" to "The parser makes the calls of `:=`. OPA cannot evaluate a call of `assign` by its name.",
    "eq" to "The parser makes the calls of `=`. The generator makes unifications itself.",
    "internal." to "The compiler makes these calls. A policy cannot call them.",
)

/** Reads a type in the JSON form of OPA, for example `{"type": "array", "dynamic": {"type": "number"}}`. */
private fun type(json: rego4k.values.Value): Type {
    val t = json as Obj
    fun list(key: String) = (t[key] as Arr?)?.items ?: emptyList()
    return when ((t["type"] as Str).value) {
        "null" -> ScalarType.NULL
        "boolean" -> ScalarType.BOOLEAN
        "number" -> ScalarType.NUMBER
        "string" -> ScalarType.STRING
        "array" -> ArrayType(list("static").map(::type), t["dynamic"]?.let(::type))
        "set" -> SetType(t["of"]?.let(::type))
        "object" -> ObjectType(
            list("static").map { (it as Obj)["key"]!! to type(it["value"]!!) },
            (t["dynamic"] as Obj?)?.let { type(it["key"]!!) to type(it["value"]!!) },
        )
        else -> list("of").ifEmpty { null }?.let { AnyType.of(it.map(::type)) } ?: Type.ANY
    }
}

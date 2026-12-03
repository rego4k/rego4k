package rego4k.caches

import rego4k.types.AnyType
import rego4k.types.ArrayType
import rego4k.types.FunctionArg
import rego4k.types.FunctionType
import rego4k.types.ObjectType
import rego4k.types.ScalarType
import rego4k.types.SetType
import rego4k.types.Type
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.MessageDigest
import java.util.HexFormat

/**
 * The canonical form of the inputs of a compile. Its SHA-256 hash is the key of a compiled policy in a [RegoCache].
 * `Rego` writes the inputs. A text has its length first, a list has its size first, and a type has the name of its
 * kind first. Thus two different inputs never give the same bytes.
 */
internal class CanonicalForm {
    private val bytes = ByteArrayOutputStream()
    private val out = DataOutputStream(bytes)

    fun text(text: String) {
        val utf8 = text.encodeToByteArray()
        out.writeInt(utf8.size)
        out.write(utf8)
    }

    fun size(size: Int) = out.writeInt(size)

    /** Writes all the parts of [type], also the names of the args of a function. Null is an unknown type. */
    fun type(type: Type?) {
        when (type) {
            null -> text("unknown")
            is ScalarType -> text(type.toString())
            is AnyType -> { text("any"); types(type.of) }
            is ArrayType -> { text("array"); types(type.static); type(type.dynamic) }
            is SetType -> { text("set"); type(type.of) }
            is ObjectType -> {
                text("object")
                size(type.static.size)
                for ((key, value) in type.static) { text(key.toString()); type(value) }
                val dynamic = type.dynamic
                if (dynamic == null) text("closed") else { text("dynamic"); type(dynamic.first); type(dynamic.second) }
            }
            is FunctionType -> {
                text("function")
                size(type.args.size)
                type.args.forEach(::arg)
                arg(type.result)
            }
        }
    }

    /** Writes the type of [arg] and its name. The type equality of [FunctionType] ignores the name, but the key must not. */
    private fun arg(arg: FunctionArg) {
        type(arg.type)
        if (arg.name == null) text("unnamed") else { text("named"); text(arg.name) }
    }

    private fun types(types: List<Type?>) {
        size(types.size)
        types.forEach(::type)
    }

    /** The SHA-256 hash of the bytes, in hexadecimal. */
    fun sha256(): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()))
}

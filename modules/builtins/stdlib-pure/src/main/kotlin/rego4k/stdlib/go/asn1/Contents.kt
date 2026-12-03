package rego4k.stdlib.go.asn1

import java.math.BigInteger
import rego4k.optins.Rego4kVolatile

/** An error of Go's encoding/asn1: a `SyntaxError` or a `StructuralError`, with the message of Go. */
@Rego4kVolatile class Asn1Error(message: String) : Exception(message) {
    companion object {
        fun syntax(message: String) = Asn1Error("asn1: syntax error: $message")
        fun structural(message: String) = Asn1Error("asn1: structure error: $message")
    }
}

/** The result of [f], or null for an [Asn1Error]. cryptobyte has the same rules as encoding/asn1, but no messages. */
@Rego4kVolatile inline fun <T> orNull(f: () -> T): T? = try { f() } catch (_: Asn1Error) { null }

/** The content of an INTEGER, as encoding/asn1's `parseBigInt`. The encoding must be minimal. */
@Rego4kVolatile fun parseInteger(content: ByteArray): BigInteger {
    if (content.isEmpty()) throw Asn1Error.structural("empty integer")
    if (content.size > 1) {
        val first = content[0].toInt() and 0xff
        val second = content[1].toInt() and 0x80
        if (first == 0 && second == 0 || first == 0xff && second == 0x80) throw Asn1Error.structural("integer not minimally-encoded")
    }
    return BigInteger(content)
}

/** The content of an INTEGER that fits in an int64, as encoding/asn1's `parseInt64`. */
@Rego4kVolatile fun parseInt64(content: ByteArray): Long {
    if (content.size > 8) throw Asn1Error.structural("integer too large")
    return parseInteger(content).toLong()
}

/** The content of a BOOLEAN: one byte, 0x00 or 0xff. */
@Rego4kVolatile fun parseBoolean(content: ByteArray): Boolean = when {
    content.size != 1 -> throw Asn1Error.syntax("invalid boolean")
    content[0].toInt() == 0 -> false
    content[0].toInt() == -1 -> true
    else -> throw Asn1Error.syntax("invalid boolean")
}

/** The content of an OBJECT IDENTIFIER. Each component is minimal and smaller than 2^31. */
@Rego4kVolatile fun parseOid(content: ByteArray): List<Int> {
    if (content.isEmpty()) throw Asn1Error.syntax("zero length OBJECT IDENTIFIER")
    val values = ArrayList<Int>()
    var value = 0L
    var bytes = 0
    for (b in content) {
        val byte = b.toInt() and 0xff
        if (bytes == 5) throw Asn1Error.structural("base 128 integer too large")
        if (bytes == 0 && byte == 0x80) throw Asn1Error.syntax("integer is not minimally encoded")
        value = (value shl 7) or (byte and 0x7f).toLong()
        bytes++
        if (byte and 0x80 == 0) {
            if (value > Int.MAX_VALUE) throw Asn1Error.structural("base 128 integer too large")
            values += value.toInt()
            value = 0
            bytes = 0
        }
    }
    if (bytes != 0) throw Asn1Error.syntax("truncated base 128 integer")
    val first = values[0]
    return (if (first < 80) listOf(first / 40, first % 40) else listOf(2, first - 80)) + values.drop(1)
}

/** A BIT STRING, as Go's `asn1.BitString`. */
@Rego4kVolatile class BitString(val bytes: ByteArray, val bitLength: Int) {
    /** Go's `RightAlign`: the bytes with the padding bits at the start instead of the end. */
    fun rightAlign(): ByteArray {
        val shift = 8 - bitLength % 8
        if (shift == 8 || bytes.isEmpty()) return bytes
        return ByteArray(bytes.size) { i ->
            val low = (bytes[i].toInt() and 0xff) shr shift
            val high = if (i == 0) 0 else (bytes[i - 1].toInt() shl (8 - shift)) and 0xff
            (high or low).toByte()
        }
    }
}

/** The content of a BIT STRING: the number of padding bits (0 to 7), then the bytes. The padding bits are zero. */
@Rego4kVolatile fun parseBitString(content: ByteArray): BitString {
    if (content.isEmpty()) throw Asn1Error.syntax("zero length BIT STRING")
    val padding = content[0].toInt() and 0xff
    if (padding > 7 || content.size == 1 && padding > 0 || content[content.size - 1].toInt() and ((1 shl padding) - 1) != 0) {
        throw Asn1Error.syntax("invalid padding bits in BIT STRING")
    }
    return BitString(content.copyOfRange(1, content.size), (content.size - 1) * 8 - padding)
}

package rego4k.stdlib.go.asn1

import rego4k.values.Str
import rego4k.optins.Rego4kVolatile

/** The characters of a PrintableString, with `*` and `&`, which Go also permits. */
@Rego4kVolatile fun isPrintable(b: Byte): Boolean {
    val c = b.toInt().toChar()
    return c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "'()+,-./ :=?*&"
}

@Rego4kVolatile fun isNumeric(b: Byte): Boolean = b.toInt().toChar() in '0'..'9' || b.toInt() == ' '.code

/** Tells if [content] is valid UTF-8, as Go's `utf8.Valid`. */
@Rego4kVolatile fun isUtf8(content: ByteArray): Boolean = Str(content).isValidUtf8

/** The 16-bit units of a BMPString, without a terminator of two zero bytes. Null if the length is odd. */
@Rego4kVolatile fun bmpUnits(content: ByteArray): List<Int>? {
    if (content.size % 2 != 0) return null
    val end = if (content.size >= 2 && content[content.size - 1].toInt() == 0 && content[content.size - 2].toInt() == 0) content.size - 2 else content.size
    return (0 until end / 2).map { ((content[2 * it].toInt() and 0xff) shl 8) or (content[2 * it + 1].toInt() and 0xff) }
}

/**
 * The content of a string type, as encoding/asn1 reads it. A T61String is the bytes as a Go string. In a BMPString,
 * an unpaired surrogate becomes U+FFFD, as in Go's `utf16.Decode`.
 */
@Rego4kVolatile fun asn1String(tag: Int, content: ByteArray): String = when (tag) {
    Tags.PRINTABLE_STRING -> if (content.all(::isPrintable)) ascii(content) else throw Asn1Error.syntax("PrintableString contains invalid character")
    Tags.NUMERIC_STRING -> if (content.all(::isNumeric)) ascii(content) else throw Asn1Error.syntax("NumericString contains invalid character")
    Tags.IA5_STRING -> if (content.all { it >= 0 }) ascii(content) else throw Asn1Error.syntax("IA5String contains invalid character")
    Tags.UTF8_STRING -> if (isUtf8(content)) String(content, Charsets.UTF_8) else throw Asn1Error.syntax("invalid UTF-8 string")
    Tags.BMP_STRING -> utf16Decode(bmpUnits(content) ?: throw Asn1Error.syntax("invalid BMPString"))
    else -> Str(content).value
}

private fun ascii(content: ByteArray) = String(content, Charsets.US_ASCII)

private fun utf16Decode(units: List<Int>): String {
    val out = StringBuilder()
    var i = 0
    while (i < units.size) {
        val unit = units[i]
        val next = units.getOrNull(i + 1)
        if (unit in 0xd800..0xdbff && next != null && next in 0xdc00..0xdfff) {
            out.append(unit.toChar()).append(next.toChar())
            i += 2
        } else {
            out.append(if (unit in 0xd800..0xdfff) '�' else unit.toChar())
            i++
        }
    }
    return out.toString()
}

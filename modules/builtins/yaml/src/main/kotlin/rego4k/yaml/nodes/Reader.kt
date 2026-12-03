package rego4k.yaml.nodes

import rego4k.builtins.BuiltinException
import rego4k.values.Str
import rego4k.optins.Rego4kVolatile

/**
 * The check of the bytes of the input in libyaml's reader (`yaml_parser_update_buffer`). A Rego string can hold
 * bytes that are not UTF-8, and libyaml rejects them with these messages. If [input] is valid UTF-8, the check passes.
 * libyaml examines each character after its decoding. Thus a control character before the first byte that is not
 * UTF-8 gives the error of the control character.
 */
@Rego4kVolatile fun checkUtf8(input: Str) {
    if (input.isValidUtf8) return
    val b = input.bytes()
    var i = 0
    while (i < b.size) {
        val lead = b[i].toInt() and 0xFF
        val width = when {
            lead and 0x80 == 0x00 -> 1
            lead and 0xE0 == 0xC0 -> 2
            lead and 0xF0 == 0xE0 -> 3
            lead and 0xF8 == 0xF0 -> 4
            else -> fail("invalid leading UTF-8 octet")
        }
        if (i + width > b.size) fail("incomplete UTF-8 octet sequence")
        var value = when (width) {
            1 -> lead
            2 -> lead and 0x1F
            3 -> lead and 0x0F
            else -> lead and 0x07
        }
        for (k in 1 until width) {
            val trailing = b[i + k].toInt() and 0xFF
            if (trailing and 0xC0 != 0x80) fail("invalid trailing UTF-8 octet")
            value = (value shl 6) + (trailing and 0x3F)
        }
        val shortest = width == 1 || (width == 2 && value >= 0x80) || (width == 3 && value >= 0x800) || (width == 4 && value >= 0x10000)
        if (!shortest) fail("invalid length of a UTF-8 sequence")
        if (value in 0xD800..0xDFFF || value > 0x10FFFF) fail("invalid Unicode character")
        if (!allowed(value)) fail("control characters are not allowed")
        i += width
    }
}

/** The characters that libyaml reads: YAML's `c-printable` without U+FFFE and U+FFFF. */
private fun allowed(c: Int) = c == 0x09 || c == 0x0A || c == 0x0D || c in 0x20..0x7E || c == 0x85 || c in 0xA0..0xD7FF ||
    c in 0xE000..0xFFFD || c in 0x10000..0x10FFFF

private fun fail(message: String): Nothing = throw BuiltinException("yaml: $message")

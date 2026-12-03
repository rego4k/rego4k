package rego4k.yaml.nodes

import rego4k.builtins.BuiltinException
import rego4k.values.Str
import rego4k.optins.Rego4kVolatile

/**
 * The check of the bytes of the input in libyaml's reader (`yaml_parser_update_buffer`). A Rego string can hold
 * bytes that are not UTF-8, and libyaml rejects them with these messages. If [input] is valid UTF-8, the check passes.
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
        i += width
    }
}

private fun fail(message: String): Nothing = throw BuiltinException("yaml: $message")

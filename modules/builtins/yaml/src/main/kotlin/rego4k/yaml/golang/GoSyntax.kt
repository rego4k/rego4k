package rego4k.yaml.golang

import rego4k.optins.Rego4kVolatile

/**
 * The text of [value] in Go syntax, as Go's `fmt` writes it with `%#v`, for example `[]interface {}{1, "a"}`.
 * In a slice or a map, a nil value is `interface {}(nil)`. go-yaml and OPA put this text in some error messages.
 */
fun goSyntax(value: GoValue, nested: Boolean = false): String = when (value) {
    GoValue.Nil -> if (nested) "interface {}(nil)" else "<nil>"
    is GoValue.Bool -> value.value.toString()
    is GoValue.Int -> value.value.toString()
    is GoValue.Uint -> "0x" + value.value.toString(16)
    is GoValue.Float -> formatFloat(value.value, 64)
    is GoValue.Str -> goQuote(value.value)
    is GoValue.Time -> goQuote(value.rfc3339Nano)
    is GoValue.Slice -> value.typeName + value.items.joinToString(", ", "{", "}") { goSyntax(it, nested = true) }
    is GoValue.Map -> value.typeName + value.entries.entries.sortedBy { goSyntax(it.key) }
        .joinToString(", ", "{", "}") { goSyntax(it.key, nested = true) + ":" + goSyntax(it.value, nested = true) }
}

/** Go's `strconv.Quote`: a double-quoted string, with escapes for the characters that Go does not print. */
@OptIn(Rego4kVolatile::class)
fun goQuote(s: String): String {
    val sb = StringBuilder("\"")
    s.codePoints().forEach { c ->
        when {
            c == '"'.code || c == '\\'.code -> sb.append('\\').appendCodePoint(c)
            c in ESCAPES -> sb.append('\\').append(ESCAPES[c])
            c < 0x20 || c == 0x7f -> sb.append("\\x%02x".format(c))
            isPrint(c) -> sb.appendCodePoint(c)
            c < 0x10000 -> sb.append("\\u%04x".format(c))
            else -> sb.append("\\U%08x".format(c))
        }
    }
    return sb.append('"').toString()
}

private val ESCAPES = mapOf(7 to 'a', 8 to 'b', 12 to 'f', 10 to 'n', 13 to 'r', 9 to 't', 11 to 'v')

/** Go's `unicode.IsPrint`: letters, marks, numbers, punctuation, symbols and the ASCII space. */
@Rego4kVolatile fun isPrint(c: Int): Boolean = c == ' '.code || when (Character.getType(c).toByte()) {
    Character.CONTROL, Character.FORMAT, Character.SURROGATE, Character.PRIVATE_USE, Character.UNASSIGNED,
    Character.SPACE_SEPARATOR, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR -> false
    else -> true
}

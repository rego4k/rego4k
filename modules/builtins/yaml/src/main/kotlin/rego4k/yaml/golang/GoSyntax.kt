@file:OptIn(rego4k.optins.Rego4kVolatile::class)

package rego4k.yaml.golang

import rego4k.optins.Rego4kVolatile

/**
 * The text of [value] in Go syntax, as Go's `fmt` writes it with `%#v`, for example `[]interface {}{1, "a"}`.
 * In a slice or a map, a nil value is `interface {}(nil)`. go-yaml and OPA put this text in some error messages.
 */
@JvmOverloads fun goSyntax(value: GoValue, nested: Boolean = false): String = when (value) {
    GoValue.Nil -> if (nested) "interface {}(nil)" else "<nil>"
    is GoValue.Bool -> value.value.toString()
    is GoValue.Int -> value.value.toString()
    is GoValue.Uint -> "0x" + value.value.toString(16)
    is GoValue.Float -> formatFloat(value.value, 64)
    is GoValue.Str -> goQuote(value.value)
    is GoValue.Time -> goQuote(value.rfc3339Nano)
    is GoValue.Slice -> value.typeName + value.items.joinToString(", ", "{", "}") { goSyntax(it, nested = true) }
    is GoValue.Map -> value.typeName + value.entries.entries.sortedWith { a, b -> compareKeys(a.key, b.key) }
        .joinToString(", ", "{", "}") { goSyntax(it.key, nested = true) + ":" + goSyntax(it.value, nested = true) }
}

/**
 * The order in which `fmt` writes the keys of a map (Go's `internal/fmtsort`). A nil key comes first. Then the keys
 * come in groups by type, in the order of the addresses of the types in the OPA binary: string, uint64, int, float64,
 * bool and time.Time. In a group, the keys come in the order of their values, and NaN comes first.
 */
private fun compareKeys(a: GoValue, b: GoValue): Int {
    val byType = TYPE_ORDER.indexOf(a::class).compareTo(TYPE_ORDER.indexOf(b::class))
    if (byType != 0) return byType
    return when (a) {
        is GoValue.Str -> java.util.Arrays.compareUnsigned(a.value.toByteArray(), (b as GoValue.Str).value.toByteArray())
        is GoValue.Uint -> a.value.compareTo((b as GoValue.Uint).value)
        is GoValue.Int -> a.value.compareTo((b as GoValue.Int).value)
        is GoValue.Float -> {
            val y = (b as GoValue.Float).value
            when {
                a.value.isNaN() -> if (y.isNaN()) 0 else -1
                y.isNaN() -> 1
                else -> a.value.compareTo(y)
            }
        }
        is GoValue.Bool -> a.value.compareTo((b as GoValue.Bool).value)
        is GoValue.Time -> a.rfc3339Nano.compareTo((b as GoValue.Time).rfc3339Nano)
        else -> 0
    }
}

private val TYPE_ORDER = listOf(
    GoValue.Nil::class, GoValue.Str::class, GoValue.Uint::class, GoValue.Int::class, GoValue.Float::class, GoValue.Bool::class, GoValue.Time::class,
)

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

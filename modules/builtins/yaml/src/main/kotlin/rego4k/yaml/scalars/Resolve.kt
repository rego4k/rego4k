@file:OptIn(rego4k.optins.Rego4kVolatile::class)

package rego4k.yaml.scalars

import rego4k.builtins.BuiltinException
import rego4k.yaml.golang.GoValue

const val NULL_TAG = "!!null"
const val BOOL_TAG = "!!bool"
const val STR_TAG = "!!str"
const val INT_TAG = "!!int"
const val FLOAT_TAG = "!!float"
const val TIMESTAMP_TAG = "!!timestamp"
const val SEQ_TAG = "!!seq"
const val MAP_TAG = "!!map"
const val BINARY_TAG = "!!binary"
const val MERGE_TAG = "!!merge"

/** A scalar with its tag and its value. */
data class Resolved(val tag: String, val value: GoValue)

/** go-yaml's short form of a tag: `tag:yaml.org,2002:int` becomes `!!int`. */
fun shortTag(tag: String): String = if (tag.startsWith(LONG_TAG_PREFIX)) "!!" + tag.removePrefix(LONG_TAG_PREFIX) else tag

private const val LONG_TAG_PREFIX = "tag:yaml.org,2002:"

/**
 * The tag and the value of the scalar [text] with the short [tag], as go-yaml's `resolve` gives them. go-yaml uses
 * the YAML 1.2 core schema, and some forms of YAML 1.1:
 * - `true`, `True` and `TRUE` are booleans, but `yes`, `on` and `y` are strings.
 * - `~`, `null`, `Null`, `NULL` and the empty text are null.
 * - Integers can have a sign, underscores and the prefixes `0x`, `0o`, `0b` and `0` (octal).
 *   An integer that is too large for an int64 is a uint64, and then a float64.
 * - A float64 that is too large (`1e400`) is a string. `.inf` and `.nan` are floats.
 * - A plain scalar such as `2001-12-14` is a timestamp.
 *
 * An empty [tag] resolves the plain scalar. An explicit tag must agree with the value: `!!int 1.5` is an error,
 * but an int can be a `!!float`. A tag that go-yaml does not resolve, such as `!foo`, gives the text as a string.
 */
fun resolve(tag: String, text: String): Resolved {
    if (tag !in RESOLVABLE_TAGS) return Resolved(tag, GoValue.Str(text))
    val resolved = if (tag == STR_TAG) Resolved(STR_TAG, GoValue.Str(text)) else resolveText(text, tag == "" || tag == TIMESTAMP_TAG)
    return when {
        tag == "" || tag == resolved.tag || tag == STR_TAG -> resolved
        tag == FLOAT_TAG && resolved.value is GoValue.Int -> Resolved(FLOAT_TAG, GoValue.Float(resolved.value.value.toDouble()))
        else -> throw BuiltinException("yaml: cannot decode ${resolved.tag} `$text` as a $tag")
    }
}

private val RESOLVABLE_TAGS = setOf("", STR_TAG, BOOL_TAG, INT_TAG, FLOAT_TAG, NULL_TAG, TIMESTAMP_TAG)

private val KNOWN_SCALARS: Map<String, Resolved> = buildMap {
    for (s in listOf("true", "True", "TRUE")) put(s, Resolved(BOOL_TAG, GoValue.Bool(true)))
    for (s in listOf("false", "False", "FALSE")) put(s, Resolved(BOOL_TAG, GoValue.Bool(false)))
    for (s in listOf("", "~", "null", "Null", "NULL")) put(s, Resolved(NULL_TAG, GoValue.Nil))
    for (s in listOf(".nan", ".NaN", ".NAN")) put(s, Resolved(FLOAT_TAG, GoValue.Float(Double.NaN)))
    for (s in listOf(".inf", ".Inf", ".INF", "+.inf", "+.Inf", "+.INF")) put(s, Resolved(FLOAT_TAG, GoValue.Float(Double.POSITIVE_INFINITY)))
    for (s in listOf("-.inf", "-.Inf", "-.INF")) put(s, Resolved(FLOAT_TAG, GoValue.Float(Double.NEGATIVE_INFINITY)))
    put("<<", Resolved(MERGE_TAG, GoValue.Str("<<")))
}

private val YAML_STYLE_FLOAT = Regex("^[-+]?(\\.[0-9]+|[0-9]+(\\.[0-9]*)?)([eE][-+]?[0-9]+)?$")

/** The first character of [text] tells which kinds of value it can be. Other texts are strings. */
private fun resolveText(text: String, timestampAllowed: Boolean): Resolved {
    val first = text.firstOrNull()
    if (first != null && first !in "+-0123456789yYnNtTfFoO~<.") return Resolved(STR_TAG, GoValue.Str(text))
    KNOWN_SCALARS[text]?.let { return it }
    if (first == '.') return float(text)?.let { Resolved(FLOAT_TAG, GoValue.Float(it)) } ?: Resolved(STR_TAG, GoValue.Str(text))
    if (first == null || first !in "+-0123456789") return Resolved(STR_TAG, GoValue.Str(text))
    if (timestampAllowed) parseTimestamp(text)?.let { return Resolved(TIMESTAMP_TAG, it) }
    val plain = text.replace("_", "")
    parseInt(plain)?.let { return Resolved(INT_TAG, GoValue.Int(it)) }
    parseUint(plain)?.let { return Resolved(INT_TAG, GoValue.Uint(it)) }
    float(plain)?.let { return Resolved(FLOAT_TAG, GoValue.Float(it)) }
    return Resolved(STR_TAG, GoValue.Str(text))
}

/** Go's `strconv.ParseFloat` of a YAML float, or null if the text is not a float or the float is too large. */
private fun float(text: String): Double? =
    if (YAML_STYLE_FLOAT.matches(text)) text.toDouble().takeUnless { it.isInfinite() } else null

/** Go's `strconv.ParseInt(text, 0, 64)`: an optional sign, then an integer as [parseUint] reads it. */
private fun parseInt(text: String): Long? {
    val negative = text.startsWith("-")
    val magnitude = parseUint(if (text.startsWith("-") || text.startsWith("+")) text.substring(1) else text) ?: return null
    return when {
        !negative && magnitude <= Long.MAX_VALUE.toULong() -> magnitude.toLong()
        negative && magnitude <= Long.MAX_VALUE.toULong() + 1u -> (0uL - magnitude).toLong()
        else -> null
    }
}

/** Go's `strconv.ParseUint(text, 0, 64)`: the prefixes `0b`, `0o` and `0x` give the base, and a leading `0` gives base 8. */
private fun parseUint(text: String): ULong? {
    if (text.isEmpty()) return null
    val lower = text.lowercase()
    val (radix, digits) = when {
        lower.length >= 3 && lower.startsWith("0b") -> 2 to text.substring(2)
        lower.length >= 3 && lower.startsWith("0o") -> 8 to text.substring(2)
        lower.length >= 3 && lower.startsWith("0x") -> 16 to text.substring(2)
        text.startsWith("0") -> 8 to text.substring(1)
        else -> 10 to text
    }
    if (digits.any { Character.digit(it, radix) < 0 || it.code > 127 }) return null
    return if (digits.isEmpty()) 0uL else digits.toULongOrNull(radix)
}

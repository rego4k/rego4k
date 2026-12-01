package rego4k.fuzz.generation.values

import rego4k.types.ScalarType
import rego4k.types.Type

/** A scalar value of the generator. It has the same value in Rego text ([rego]) and in JSON text ([json]). */
sealed interface Literal {
    val type: Type
    val rego: String
    val json: String

    /** A number. Its [text] is the same in Rego and in JSON, for example `1.0` or `1e2`. */
    data class Number(val text: String) : Literal {
        override val type get() = ScalarType.NUMBER
        override val rego get() = text
        override val json get() = text
    }

    /** A string. The [form] tells how the text writes the string. */
    data class Text(val value: String, val form: Form = Form.QUOTED) : Literal {
        override val type get() = ScalarType.STRING
        override val rego get() = if (form == Form.RAW) "`$value`" else quote(value, form == Form.ESCAPED)
        override val json get() = quote(value, form == Form.ESCAPED)
    }

    /** `true`, `false` or `null`. */
    data class Keyword(val text: String) : Literal {
        override val type get() = if (text == "null") ScalarType.NULL else ScalarType.BOOLEAN
        override val rego get() = text
        override val json get() = text
    }

    /**
     * The forms of a string in the text. JSON has no raw strings, so the JSON text of a [RAW] string is [QUOTED].
     * - [QUOTED]: `"é"`. Only `"`, `\` and the control characters have an escape.
     * - [ESCAPED]: `"\u00e9"`. Each character that is not printable ASCII has an escape, also `/` (`\/`).
     * - [RAW]: a Rego raw string, for example `` `é` ``. The value has no backquote.
     */
    enum class Form { QUOTED, ESCAPED, RAW }
}

/**
 * Writes [s] as a string in Rego or JSON. Only `"`, `\` and the control characters have an escape.
 * If [escapeAll] is true, each character that is not printable ASCII has an escape too, and `/` is `\/`.
 */
fun quote(s: String, escapeAll: Boolean = false): String = buildString {
    append('"')
    for (c in s) when {
        c == '"' -> append("\\\"")
        c == '\\' -> append("\\\\")
        c == '\n' -> append("\\n")
        c == '\t' -> append("\\t")
        c == '\r' -> append("\\r")
        c == '\b' -> append("\\b")
        c == '\u000c' -> append("\\f")
        escapeAll && c == '/' -> append("\\/")
        c < ' ' || (escapeAll && c > '~') -> append("\\u%04x".format(c.code))
        else -> append(c)
    }
    append('"')
}

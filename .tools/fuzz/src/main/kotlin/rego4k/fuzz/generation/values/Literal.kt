package rego4k.fuzz.generation.values

import rego4k.types.Type

/** A scalar value of the generator. It has the same value in Rego text ([rego]) and in JSON text ([json]). */
sealed interface Literal {
    val type: Type
    val rego: String
    val json: String

    /** A number. Its [text] is the same in Rego and in JSON, for example `1.0` or `1e2`. */
    data class Number(val text: String) : Literal {
        override val type get() = Type.NUMBER
        override val rego get() = text
        override val json get() = text
    }

    /** A string. */
    data class Text(val value: String) : Literal {
        override val type get() = Type.STRING
        override val rego get() = quote(value)
        override val json get() = quote(value)
    }

    /** `true`, `false` or `null`. */
    data class Keyword(val text: String) : Literal {
        override val type get() = if (text == "null") Type.NULL else Type.BOOLEAN
        override val rego get() = text
        override val json get() = text
    }
}

/** Writes [s] as a string in Rego or JSON. Only `"`, `\` and the control characters have an escape. */
fun quote(s: String): String = buildString {
    append('"')
    for (c in s) when {
        c == '"' -> append("\\\"")
        c == '\\' -> append("\\\\")
        c == '\n' -> append("\\n")
        c == '\t' -> append("\\t")
        c < ' ' -> append("\\u%04x".format(c.code))
        else -> append(c)
    }
    append('"')
}

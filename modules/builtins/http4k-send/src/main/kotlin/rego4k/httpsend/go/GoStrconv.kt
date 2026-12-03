package rego4k.httpsend.go

import java.math.BigInteger
import rego4k.optins.Rego4kVolatile

/** Ports of the functions of Go's `strconv` package that `http.send` uses in its messages and in its options. */
@Rego4kVolatile object GoStrconv {
    /**
     * Go's `strconv.Quote` of [s]. It escapes `"`, `\` and the ASCII control characters, and it keeps all other characters.
     * Go also escapes the characters that Unicode cannot print, but the texts in the messages of `http.send` rarely have them.
     */
    fun quote(s: String): String = buildString {
        append('"')
        for (c in s) when (c) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\u0007' -> append("\\a")
            '\b' -> append("\\b")
            '\u000C' -> append("\\f")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            '\u000B' -> append("\\v")
            else -> if (c < ' ' || c == '\u007F') append("\\x%02x".format(c.code)) else append(c)
        }
        append('"')
    }

    /** Go's `strconv.ParseBool`. */
    fun parseBool(s: String): Boolean = when (s) {
        "1", "t", "T", "TRUE", "true", "True" -> true
        "0", "f", "F", "FALSE", "false", "False" -> false
        else -> throw GoError("strconv.ParseBool: parsing ${quote(s)}: invalid syntax")
    }

    /** Throws the error of Go's `strconv.ParseInt(s, 10, 32)`, if it gives one. */
    fun checkInt32(s: String) {
        if (!s.matches(DECIMAL)) throw GoError("strconv.ParseInt: parsing ${quote(s)}: invalid syntax")
        if (BigInteger(s.removePrefix("+")).bitLength() >= 32) throw GoError("strconv.ParseInt: parsing ${quote(s)}: value out of range")
    }

    private val DECIMAL = Regex("[+-]?[0-9]+")
}

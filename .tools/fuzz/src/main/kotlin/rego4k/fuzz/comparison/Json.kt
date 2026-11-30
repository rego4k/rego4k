package rego4k.fuzz.comparison

import java.math.BigDecimal

/**
 * A JSON value that keeps the text of each number, for example `1.0` and `1e2`. The fuzzer reads the JSON of OPA and of
 * rego4k with it, so that it can compare the text that each engine writes. The parser does not use the JSON code of
 * rego4k, because that code is under test.
 */
sealed interface Json {
    /**
     * The canonical text of the value: no whitespace, the members of an object sorted by their keys (in the order of the
     * code points), and a string with the escapes `\"`, `\\` and `\u00XX` (for a control character) only.
     * If [exactNumbers] is false, a number is the plain text of its value without trailing zeros, so `1.0`, `1` and
     * `1e0` are the same.
     */
    fun text(exactNumbers: Boolean = true): String

    data class Object(val members: Map<String, Json>) : Json {
        operator fun get(key: String) = members[key]

        override fun text(exactNumbers: Boolean) = members.entries.sortedWith { a, b -> compareCodePoints(a.key, b.key) }
            .joinToString(",", "{", "}") { (k, v) -> quote(k) + ":" + v.text(exactNumbers) }
    }

    data class Array(val items: List<Json>) : Json {
        override fun text(exactNumbers: Boolean) = items.joinToString(",", "[", "]") { it.text(exactNumbers) }
    }

    data class Text(val value: String) : Json {
        override fun text(exactNumbers: Boolean) = quote(value)
    }

    /** A number, with the text of the document. */
    data class Number(val literal: String) : Json {
        override fun text(exactNumbers: Boolean) = if (exactNumbers) literal else BigDecimal(literal).stripTrailingZeros().toPlainString()
    }

    /** `true`, `false` or `null`. */
    data class Keyword(val word: String) : Json {
        override fun text(exactNumbers: Boolean) = word
    }

    companion object {
        /** Reads the JSON [text]. */
        fun parse(text: String): Json = Parser(text).document()

        private fun quote(s: String): String = buildString {
            append('"')
            for (c in s) when {
                c == '"' -> append("\\\"")
                c == '\\' -> append("\\\\")
                c < ' ' -> append("\\u%04x".format(c.code))
                else -> append(c)
            }
            append('"')
        }

        private fun compareCodePoints(a: String, b: String): Int {
            val x = a.codePoints().toArray()
            val y = b.codePoints().toArray()
            return x.zip(y).firstOrNull { (p, q) -> p != q }?.let { (p, q) -> p.compareTo(q) } ?: x.size.compareTo(y.size)
        }
    }

    private class Parser(private val text: String) {
        private var i = 0

        fun document(): Json = value().also {
            space()
            require(i == text.length) { "text after the JSON value at $i: $text" }
        }

        private fun value(): Json {
            space()
            require(i < text.length) { "no JSON value: $text" }
            return when (text[i]) {
                '{' -> Object(LinkedHashMap<String, Json>().also { members -> list('}') { space(); val k = string(); space(); expect(':'); members[k] = value() } })
                '[' -> Array(mutableListOf<Json>().also { items -> list(']') { items += value() } })
                '"' -> Text(string())
                't' -> keyword("true")
                'f' -> keyword("false")
                'n' -> keyword("null")
                else -> number()
            }
        }

        /** Reads the elements of an object or an array, from the open bracket to [close], with [element] for each one. */
        private fun list(close: Char, element: () -> Unit) {
            i++
            space()
            var first = true
            while (text[i] != close) {
                if (!first) expect(',')
                first = false
                element()
                space()
            }
            i++
        }

        private fun string(): String {
            expect('"')
            val s = StringBuilder()
            while (text[i] != '"') {
                val c = text[i++]
                if (c != '\\') { s.append(c); continue }
                when (val e = text[i++]) {
                    'u' -> { s.append(text.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                    'b' -> s.append('\b')
                    'f' -> s.append('\u000c')
                    'n' -> s.append('\n')
                    'r' -> s.append('\r')
                    't' -> s.append('\t')
                    else -> s.append(e)
                }
            }
            i++
            return s.toString()
        }

        private fun number(): Json {
            val start = i
            while (i < text.length && (text[i].isDigit() || text[i] in "+-.eE")) i++
            require(i > start) { "not JSON at $start: $text" }
            return Number(text.substring(start, i))
        }

        private fun keyword(word: String): Json {
            require(text.startsWith(word, i)) { "not JSON at $i: $text" }
            i += word.length
            return Keyword(word)
        }

        private fun expect(c: Char) {
            require(text[i] == c) { "'$c' expected at $i: $text" }
            i++
        }

        private fun space() {
            while (i < text.length && text[i] in " \t\r\n") i++
        }
    }
}

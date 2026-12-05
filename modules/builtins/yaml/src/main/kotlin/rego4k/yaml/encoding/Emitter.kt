@file:OptIn(rego4k.optins.Rego4kVolatile::class)

package rego4k.yaml.encoding

import rego4k.yaml.golang.GoValue
import rego4k.yaml.golang.formatFloat
import rego4k.yaml.scalars.STR_TAG
import rego4k.yaml.scalars.resolve
import rego4k.optins.Rego4kVolatile

/**
 * Writes a [GoValue] as one YAML document, as go-yaml's encoder (a port of libyaml's emitter) does with an indent
 * of 2 and no limit on the width of a line:
 * - A non-empty collection is a block. An empty collection is `[]` or `{}`.
 * - The keys of a mapping are in the order of [compareKeys].
 * - A string is plain if it does not look like another value and has no special characters.
 *   Else it is single-quoted or double-quoted, or a literal block if it has a line feed.
 *
 * The state is the state of libyaml's emitter: the column, the indent of the current collection, and two flags.
 * [whitespace] is true after a space or an indicator such as `- `. [indention] is true while a line has only spaces.
 */
@Rego4kVolatile class Emitter {
    private val out = StringBuilder()
    private var column = 0
    private var whitespace = true
    private var indention = true
    private var indent = -1
    private val indents = ArrayList<Int>()

    fun document(value: GoValue): String {
        node(Item(value, simpleKey = false, inSequence = false))
        writeIndent()
        return out.toString()
    }

    /** A value to write. [inSequence] is true for an item of a block sequence. [simpleKey] is true for a key on the line of its value. */
    private data class Item(val value: GoValue, val simpleKey: Boolean, val inSequence: Boolean)

    /** A [DeepRecursiveFunction] keeps the nested calls on the heap, not on the stack, so a value can have any depth of nesting. */
    private val node = DeepRecursiveFunction<Item, Unit> { (value, simpleKey, inSequence) ->
        when (value) {
            GoValue.Nil -> scalar("null", Style.PLAIN, simpleKey, inSequence)
            is GoValue.Bool -> scalar(value.value.toString(), Style.PLAIN, simpleKey, inSequence)
            is GoValue.Int -> scalar(value.value.toString(), Style.PLAIN, simpleKey, inSequence)
            is GoValue.Uint -> scalar(value.value.toString(), Style.PLAIN, simpleKey, inSequence)
            is GoValue.Float -> scalar(floatText(value.value), Style.PLAIN, simpleKey, inSequence)
            is GoValue.Str -> scalar(value.value, stringStyle(value.value), simpleKey, inSequence)
            is GoValue.Time -> scalar(value.rfc3339Nano, Style.PLAIN, simpleKey, inSequence)
            is GoValue.Slice -> if (value.items.isEmpty()) emptyCollection("[", "]") else sequence(value.items, inSequence)
            is GoValue.Map -> if (value.entries.isEmpty()) emptyCollection("{", "}") else mapping(value.entries, inSequence)
        }
    }

    private suspend fun DeepRecursiveScope<Item, Unit>.sequence(items: List<GoValue>, inSequence: Boolean) {
        increaseIndent(flow = false, inSequence)
        for (item in items) {
            writeIndent()
            writeIndicator("-", needWhitespace = true, isWhitespace = false, isIndention = true)
            callRecursive(Item(item, simpleKey = false, inSequence = true))
        }
        indent = indents.removeLast()
    }

    /** A key is on the line of its value if it has one line and at most 128 bytes. Else it follows `? `. */
    private suspend fun DeepRecursiveScope<Item, Unit>.mapping(entries: Map<GoValue, GoValue>, inSequence: Boolean) {
        increaseIndent(flow = false, inSequence)
        for ((key, value) in entries.entries.sortedWith { a, b -> compareKeys(a.key, b.key) }) {
            writeIndent()
            val text = (key as GoValue.Str).value
            if (!ScalarAnalysis(text).multiline && text.toByteArray().size <= 128) {
                callRecursive(Item(key, simpleKey = true, inSequence = false))
                writeIndicator(":", needWhitespace = false, isWhitespace = false, isIndention = false)
            } else {
                writeIndicator("?", needWhitespace = true, isWhitespace = false, isIndention = true)
                callRecursive(Item(key, simpleKey = false, inSequence = false))
                writeIndent()
                writeIndicator(":", needWhitespace = true, isWhitespace = false, isIndention = true)
            }
            callRecursive(Item(value, simpleKey = false, inSequence = false))
        }
        indent = indents.removeLast()
    }

    private fun emptyCollection(start: String, end: String) {
        writeIndicator(start, needWhitespace = true, isWhitespace = true, isIndention = false)
        writeIndicator(end, needWhitespace = false, isWhitespace = false, isIndention = false)
    }

    /** go-yaml's `encoder.stringv`: a string that looks like another value, or like a YAML 1.1 value, is quoted. */
    private fun stringStyle(s: String): Style = when {
        '\n' in s -> Style.LITERAL
        resolve("", s).tag == STR_TAG && !BASE_60_FLOAT.matches(s) && s !in YAML_1_1_BOOLEANS -> Style.PLAIN
        else -> Style.DOUBLE_QUOTED
    }

    /** libyaml's `yaml_emitter_select_scalar_style`: the requested [style], or a style that can write the [value]. */
    private fun scalar(value: String, style: Style, simpleKey: Boolean, inSequence: Boolean) {
        val analysis = ScalarAnalysis(value)
        var selected = if (simpleKey && analysis.multiline) Style.DOUBLE_QUOTED else style
        if (selected == Style.PLAIN && (!analysis.plainAllowed || value.isEmpty() && simpleKey)) selected = Style.SINGLE_QUOTED
        if (selected == Style.SINGLE_QUOTED && !analysis.singleQuotedAllowed) selected = Style.DOUBLE_QUOTED
        if (selected == Style.LITERAL && (!analysis.blockAllowed || simpleKey)) selected = Style.DOUBLE_QUOTED
        increaseIndent(flow = true, inSequence)
        when (selected) {
            Style.PLAIN -> writePlain(value)
            Style.SINGLE_QUOTED -> writeSingleQuoted(value)
            Style.DOUBLE_QUOTED -> writeDoubleQuoted(value)
            Style.LITERAL -> writeLiteral(value)
        }
        indent = indents.removeLast()
    }

    /** A plain scalar has no line breaks, and the emitter does not fold long lines. */
    private fun writePlain(value: String) {
        if (value.isNotEmpty() && !whitespace) put(' ')
        value.codePoints().forEach { put(it) }
        if (value.isNotEmpty()) whitespace = false
        indention = false
    }

    private fun writeSingleQuoted(value: String) {
        writeIndicator("'", needWhitespace = true, isWhitespace = false, isIndention = false)
        var breaks = false
        value.codePoints().forEach { c ->
            when {
                c == ' '.code -> put(c)
                isBreak(c) -> {
                    if (!breaks && c == '\n'.code) putBreak()
                    writeBreak(c)
                    breaks = true
                }
                else -> {
                    if (breaks) writeIndent()
                    if (c == '\''.code) put('\'')
                    put(c)
                    indention = false
                    breaks = false
                }
            }
        }
        writeIndicator("'", needWhitespace = false, isWhitespace = false, isIndention = false)
        whitespace = false
        indention = false
    }

    /** libyaml escapes each character of a value that starts with a byte order mark. */
    private fun writeDoubleQuoted(value: String) {
        writeIndicator("\"", needWhitespace = true, isWhitespace = false, isIndention = false)
        val bom = value.startsWith('﻿')
        value.codePoints().forEach { c ->
            if (!isPrintable(c) || bom || isBreak(c) || c == '"'.code || c == '\\'.code) {
                put('\\')
                val escape = ESCAPES[c] ?: when {
                    c <= 0xFF -> "x%02X".format(c)
                    c <= 0xFFFF -> "u%04X".format(c)
                    else -> "U%08X".format(c)
                }
                escape.codePoints().forEach { put(it) }
            } else {
                put(c)
            }
        }
        writeIndicator("\"", needWhitespace = false, isWhitespace = false, isIndention = false)
        whitespace = false
        indention = false
    }

    private fun writeLiteral(value: String) {
        writeIndicator("|", needWhitespace = true, isWhitespace = false, isIndention = false)
        writeBlockScalarHints(value)
        putBreak()
        whitespace = true
        var breaks = true
        value.codePoints().forEach { c ->
            if (isBreak(c)) {
                writeBreak(c)
                breaks = true
            } else {
                if (breaks) writeIndent()
                put(c)
                indention = false
                breaks = false
            }
        }
    }

    /**
     * The indentation indicator `2` if the value starts with a space or a line break, and the chomping indicator:
     * `-` if the value does not end with a line break, `+` if it ends with two line breaks or is one line break.
     */
    private fun writeBlockScalarHints(value: String) {
        val chars = value.codePoints().toArray()
        if (chars.isNotEmpty() && (chars[0] == ' '.code || isBreak(chars[0]))) {
            writeIndicator("2", needWhitespace = false, isWhitespace = false, isIndention = false)
        }
        val chomping = when {
            chars.isEmpty() || !isBreak(chars.last()) -> "-"
            chars.size == 1 || isBreak(chars[chars.size - 2]) -> "+"
            else -> null
        }
        if (chomping != null) writeIndicator(chomping, needWhitespace = false, isWhitespace = false, isIndention = false)
    }

    /**
     * libyaml's `yaml_emitter_increase_indent`. In an item of a block sequence, the indent skips the `- `.
     * Else it goes to the next multiple of 2.
     */
    private fun increaseIndent(flow: Boolean, inSequence: Boolean) {
        indents.add(indent)
        indent = when {
            indent < 0 -> if (flow) 2 else 0
            inSequence -> indent + 2
            else -> 2 * ((indent + 2) / 2)
        }
    }

    /** Starts a new line, unless the line has only spaces up to the indent. Then writes spaces up to the indent. */
    private fun writeIndent() {
        val indent = maxOf(indent, 0)
        if (!indention || column > indent || column == indent && !whitespace) putBreak()
        while (column < indent) put(' ')
        whitespace = true
    }

    private fun writeIndicator(indicator: String, needWhitespace: Boolean, isWhitespace: Boolean, isIndention: Boolean) {
        if (needWhitespace && !whitespace) put(' ')
        indicator.forEach { put(it) }
        whitespace = isWhitespace
        indention = indention && isIndention
    }

    private fun writeBreak(c: Int) {
        if (c == '\n'.code) {
            putBreak()
        } else {
            put(c)
            column = 0
            indention = true
        }
    }

    private fun putBreak() {
        out.append('\n')
        column = 0
        indention = true
    }

    private fun put(c: Char) = put(c.code)

    private fun put(c: Int) {
        out.appendCodePoint(c)
        column++
    }

    private enum class Style { PLAIN, SINGLE_QUOTED, DOUBLE_QUOTED, LITERAL }

    private companion object {
        /** YAML 1.1 sexagesimal floats such as `1:30`. go-yaml quotes them for other YAML 1.1 parsers. */
        val BASE_60_FLOAT = Regex("^[-+]?[0-9][0-9_]*(?::[0-5]?[0-9])+(?:\\.[0-9_]*)?$")

        val YAML_1_1_BOOLEANS = setOf("y", "Y", "yes", "Yes", "YES", "on", "On", "ON", "n", "N", "no", "No", "NO", "off", "Off", "OFF")

        val ESCAPES = mapOf(
            0x00 to "0", 0x07 to "a", 0x08 to "b", 0x09 to "t", 0x0A to "n", 0x0B to "v", 0x0C to "f", 0x0D to "r", 0x1B to "e",
            0x22 to "\"", 0x5C to "\\", 0x85 to "N", 0xA0 to "_", 0x2028 to "L", 0x2029 to "P",
        )

        /** go-yaml's `encoder.floatv`: Go's shortest text, and `.inf`, `-.inf` and `.nan`. */
        fun floatText(x: Double): String = when (val text = formatFloat(x, 64)) {
            "+Inf" -> ".inf"
            "-Inf" -> "-.inf"
            "NaN" -> ".nan"
            else -> text
        }
    }
}

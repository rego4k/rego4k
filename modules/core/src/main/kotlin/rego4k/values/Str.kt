package rego4k.values

/**
 * A Rego string. As in Go, a string is a sequence of bytes. The bytes are usually UTF-8, but a builtin such as
 * `base64.decode` can make a string of any bytes. The bytes are the value: [equals], [hashCode] and the order of
 * values use them. The order of UTF-8 bytes is the order of the code points, so valid strings sort by code point.
 *
 * [value] is the text of the string, for the builtins that work on text. Each byte that does not start a valid UTF-8
 * sequence is one U+FFFD in the text, as in a Go `range` loop over the string. Thus two different strings can have the
 * same text, for example the byte 0xFF and the UTF-8 bytes of U+FFFD. Use [bytes] if a builtin reads the bytes, as
 * `base64.encode` and the hashes do.
 *
 * A Str makes its bytes and its text when it is made, and keeps both in final fields. It copies the bytes that it
 * gets, and [bytes] gives a copy, so no code can change its bytes. The other designs are not as simple:
 * - A Str with only the bytes must decode the text again for each builtin that reads it, or keep a lazy cache.
 * - A Str with a `String` for valid UTF-8 and bytes for other strings has two forms, and each operation must
 *   handle both.
 *
 * The cost of this design is one UTF-8 encoding for each Str that is made from a Kotlin `String`, and the memory of
 * the bytes.
 */
class Str : Value {
    private val utf8: ByteArray

    /** The text of the string. Each byte that is not part of a valid UTF-8 sequence is one U+FFFD. */
    val value: String

    /** True if the bytes are valid UTF-8. Then [value] holds all the information of the bytes. */
    val isValidUtf8: Boolean

    /** The string of the UTF-8 bytes of [text]. UTF-8 cannot encode a lone surrogate, so each one becomes U+FFFD. */
    constructor(text: String) : super() {
        value = withoutLoneSurrogates(text)
        utf8 = value.toByteArray(Charsets.UTF_8)
        isValidUtf8 = true
    }

    /** The string of [bytes], which can be any bytes. The string keeps a copy of [bytes]. */
    constructor(bytes: ByteArray) : super() {
        utf8 = bytes.copyOf()
        isValidUtf8 = validUtf8(utf8)
        value = if (isValidUtf8) String(utf8, Charsets.UTF_8) else buildString(utf8.size) {
            forEachRune(onRune = { appendCodePoint(it) }, onInvalidByte = { append('\uFFFD') })
        }
    }

    override val sortOrder = 3
    override val typeName = "string"

    /** A copy of the bytes of the string. */
    fun bytes(): ByteArray = utf8.copyOf()

    /**
     * Reads the bytes as Go's `utf8.DecodeRune` does. For each valid UTF-8 sequence, it calls [onRune] with its code
     * point. For each other byte, it calls [onInvalidByte] with the byte (0 to 255). Thus a sequence that has only 3 of
     * its 4 bytes gives 3 invalid bytes.
     */
    fun forEachRune(onRune: (Int) -> Unit, onInvalidByte: (Int) -> Unit) {
        var i = 0
        while (i < utf8.size) {
            val size = sequenceSize(utf8, i)
            if (size == 0) {
                onInvalidByte(utf8[i].toInt() and 0xFF)
                i++
            } else {
                onRune(codePoint(utf8, i, size))
                i += size
            }
        }
    }

    /**
     * The text of the string, with each byte that is not UTF-8 as the lone surrogate U+DC80 to U+DCFF, as Python's
     * `surrogateescape` writes it. Thus the text keeps all the information of the bytes. The parser reads such text: it
     * reports each lone surrogate as a byte that is not UTF-8, as OPA's scanner does. [ofEscapedText] gives the bytes again.
     */
    fun escapedText(): String = if (isValidUtf8) value else buildString(utf8.size) {
        forEachRune(onRune = { appendCodePoint(it) }, onInvalidByte = { append((0xDC00 + it).toChar()) })
    }

    /** Compares the bytes, as Go compares strings. */
    fun compareBytes(other: Str): Int = java.util.Arrays.compareUnsigned(utf8, other.utf8)

    override fun equals(other: Any?) = other is Str && utf8.contentEquals(other.utf8)

    /** The hash of the text. Equal bytes have equal text, so equal strings have equal hashes. */
    override fun hashCode() = value.hashCode()

    companion object {
        /**
         * The string of the bytes of [parts], with the bytes of [separator] between them, as Go's `strings.Join` gives.
         * The result keeps each byte that is not UTF-8.
         */
        @JvmOverloads fun join(parts: List<Str>, separator: Str = Str("")): Str =
            if (separator.isValidUtf8 && parts.all { it.isValidUtf8 }) Str(parts.joinToString(separator.value) { it.value })
            else Str(java.io.ByteArrayOutputStream().apply {
                parts.forEachIndexed { i, part ->
                    if (i > 0) write(separator.utf8)
                    write(part.utf8)
                }
            }.toByteArray())

        /**
         * The string of [text] from [escapedText]: each lone surrogate U+DC80 to U+DCFF is its low byte. Each other lone
         * surrogate becomes U+FFFD.
         */
        fun ofEscapedText(text: String): Str {
            if (text.none { it.isSurrogate() }) return Str(text)
            val bytes = java.io.ByteArrayOutputStream(text.length)
            var i = 0
            while (i < text.length) {
                val pair = text[i].isHighSurrogate() && text.getOrNull(i + 1)?.isLowSurrogate() == true
                val end = i + if (pair) 2 else 1
                val c = text[i]
                if (!pair && c in '\uDC80'..'\uDCFF') bytes.write(c.code and 0xFF)
                else bytes.write(withoutLoneSurrogates(text.substring(i, end)).toByteArray(Charsets.UTF_8))
                i = end
            }
            return Str(bytes.toByteArray())
        }

        /** [text] with U+FFFD for each lone surrogate. If [text] has no lone surrogate, the result is [text]. */
        private fun withoutLoneSurrogates(text: String): String {
            if (text.none { it.isSurrogate() }) return text
            val sb = StringBuilder(text.length)
            var i = 0
            while (i < text.length) {
                val c = text[i]
                if (c.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) {
                    sb.append(c).append(text[i + 1])
                    i += 2
                } else {
                    sb.append(if (c.isSurrogate()) '\uFFFD' else c)
                    i++
                }
            }
            return sb.toString()
        }

        private fun validUtf8(b: ByteArray): Boolean {
            var i = 0
            while (i < b.size) {
                val size = sequenceSize(b, i)
                if (size == 0) return false
                i += size
            }
            return true
        }

        /** The code point of the valid UTF-8 sequence of [size] bytes at [i]. */
        private fun codePoint(b: ByteArray, i: Int, size: Int): Int {
            fun bits(k: Int) = b[i + k].toInt() and 0x3F
            val b0 = b[i].toInt() and 0xFF
            return when (size) {
                1 -> b0
                2 -> (b0 and 0x1F shl 6) or bits(1)
                3 -> (b0 and 0x0F shl 12) or (bits(1) shl 6) or bits(2)
                else -> (b0 and 0x07 shl 18) or (bits(1) shl 12) or (bits(2) shl 6) or bits(3)
            }
        }

        /** The size of the valid UTF-8 sequence at [i], or 0. The ranges of the second byte are those of Go's `utf8.first`. */
        private fun sequenceSize(b: ByteArray, i: Int): Int {
            val b0 = b[i].toInt() and 0xFF
            fun continuation(k: Int, range: IntRange = 0x80..0xBF) = i + k < b.size && (b[i + k].toInt() and 0xFF) in range
            return when (b0) {
                in 0x00..0x7F -> 1
                in 0xC2..0xDF -> if (continuation(1)) 2 else 0
                0xE0 -> if (continuation(1, 0xA0..0xBF) && continuation(2)) 3 else 0
                0xED -> if (continuation(1, 0x80..0x9F) && continuation(2)) 3 else 0
                in 0xE1..0xEF -> if (continuation(1) && continuation(2)) 3 else 0
                0xF0 -> if (continuation(1, 0x90..0xBF) && continuation(2) && continuation(3)) 4 else 0
                in 0xF1..0xF3 -> if (continuation(1) && continuation(2) && continuation(3)) 4 else 0
                0xF4 -> if (continuation(1, 0x80..0x8F) && continuation(2) && continuation(3)) 4 else 0
                else -> 0
            }
        }
    }
}

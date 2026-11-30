package rego4k.stdlib.go

/**
 * The string of the UTF-8 [bytes], as Go reads a string that can hold bytes that are not UTF-8.
 * Each byte that does not start a valid UTF-8 sequence becomes one U+FFFD, as in Go's `utf8.DecodeRune`.
 * Thus a sequence that has only 3 of its 4 bytes gives 3 U+FFFD.
 */
internal fun goString(bytes: ByteArray): String {
    val sb = StringBuilder(bytes.size)
    forEachRune(bytes, onRune = { sb.appendCodePoint(it) }, onInvalidByte = { sb.append('�') })
    return sb.toString()
}

/** Reads the UTF-8 [bytes] as Go's `utf8.DecodeRune` does: a code point for each valid sequence, else one invalid byte. */
internal fun forEachRune(bytes: ByteArray, onRune: (Int) -> Unit, onInvalidByte: (Int) -> Unit) {
    var i = 0
    while (i < bytes.size) {
        val size = validSequenceSize(bytes, i)
        if (size == 0) {
            onInvalidByte(bytes[i].toInt() and 0xFF)
            i++
        } else {
            onRune(String(bytes, i, size, Charsets.UTF_8).codePointAt(0))
            i += size
        }
    }
}

/** The size of the valid UTF-8 sequence at [i], or 0. The ranges of the second byte are those of Go's `utf8.first`. */
private fun validSequenceSize(b: ByteArray, i: Int): Int {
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

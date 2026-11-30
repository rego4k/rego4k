package rego4k.stdlib.encodings

import java.io.ByteArrayOutputStream

/**
 * A port of the decoder of Go's `encoding/base64` with padding: `base64.StdEncoding` and `base64.URLEncoding`.
 * The decoder needs the padding, and it skips each `\r` and `\n`. As in Go, it reads the UTF-8 bytes of the text,
 * and the offset in an error is a byte offset.
 */
internal class Base64(alphabet: String) {
    class CorruptInputException(offset: Int) : Exception("illegal base64 data at input byte $offset")

    private val decodeMap = IntArray(256) { -1 }.also { map -> alphabet.forEachIndexed { i, c -> map[c.code] = i } }

    fun decode(text: String): ByteArray {
        val src = text.toByteArray()
        val out = ByteArrayOutputStream()
        var si = 0
        while (si < src.size) si = decodeQuantum(src, si, out)
        return out.toByteArray()
    }

    /** Go's `decodeQuantum`: decodes the next 4 characters (without `\r` and `\n`) at [start], and returns the next index. */
    private fun decodeQuantum(src: ByteArray, start: Int, out: ByteArrayOutputStream): Int {
        fun isNewline(i: Int) = src[i] == '\n'.code.toByte() || src[i] == '\r'.code.toByte()
        val dbuf = IntArray(4)
        var dlen = 4
        var si = start
        var j = 0
        var trailingError: CorruptInputException? = null
        while (j < 4) {
            if (si == src.size) {
                if (j == 0) return si
                throw CorruptInputException(si - j)
            }
            val input = src[si].toInt() and 0xFF
            si++
            if (decodeMap[input] >= 0) {
                dbuf[j++] = decodeMap[input]
                continue
            }
            if (input == '\n'.code || input == '\r'.code) continue
            if (input != '='.code || j < 2) throw CorruptInputException(si - 1)
            if (j == 2) {
                // The padding of 2 characters: "==".
                while (si < src.size && isNewline(si)) si++
                if (si == src.size) throw CorruptInputException(src.size)
                if (src[si] != '='.code.toByte()) throw CorruptInputException(si - 1)
                si++
            }
            while (si < src.size && isNewline(si)) si++
            if (si < src.size) trailingError = CorruptInputException(si)
            dlen = j
            break
        }
        val v = (dbuf[0] shl 18) or (dbuf[1] shl 12) or (dbuf[2] shl 6) or dbuf[3]
        val bytes = byteArrayOf((v shr 16).toByte(), (v shr 8).toByte(), v.toByte())
        out.write(bytes, 0, dlen - 1)
        if (trailingError != null) throw trailingError
        return si
    }

    companion object {
        val std = Base64("ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/")
        val url = Base64("ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_")
    }
}

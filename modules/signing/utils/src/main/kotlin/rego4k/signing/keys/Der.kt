package rego4k.signing.keys

import rego4k.optins.Rego4kVolatile

/**
 * A minimal DER reader and writer, for the key formats that the JDK does not read directly:
 * PKCS#1 RSA keys, SEC1 EC private keys, and the `r` and `s` of an ECDSA signature.
 * A DER value is a tag, a length and the content. A SEQUENCE (tag 0x30) holds other DER values.
 */
@Rego4kVolatile object Der {
    const val INTEGER = 0x02
    const val BIT_STRING = 0x03
    const val OCTET_STRING = 0x04
    const val NULL = 0x05
    const val OBJECT_ID = 0x06
    const val SEQUENCE = 0x30

    /** One DER value: its [tag] and its [content]. */
    class Element(val tag: Int, val content: ByteArray) {
        /** The values in a SEQUENCE, or in a context tag such as `[0]`. */
        fun children(): List<Element> = readAll(content)
    }

    fun read(bytes: ByteArray): Element = readAll(bytes).single()

    /** The DER values in [bytes], one after the other. */
    fun readAll(bytes: ByteArray): List<Element> {
        val out = mutableListOf<Element>()
        var i = 0
        while (i < bytes.size) {
            val tag = bytes[i++].toInt() and 0xff
            var length = bytes[i++].toInt() and 0xff
            if (length and 0x80 != 0) {
                val count = length and 0x7f
                length = 0
                repeat(count) { length = (length shl 8) or (bytes[i++].toInt() and 0xff) }
            }
            out += Element(tag, bytes.copyOfRange(i, i + length))
            i += length
        }
        return out
    }

    fun encode(tag: Int, content: ByteArray): ByteArray = byteArrayOf(tag.toByte()) + length(content.size) + content

    fun sequence(vararg items: ByteArray): ByteArray = encode(SEQUENCE, items.fold(ByteArray(0)) { a, b -> a + b })

    private fun length(n: Int): ByteArray = when {
        n < 0x80 -> byteArrayOf(n.toByte())
        n < 0x100 -> byteArrayOf(0x81.toByte(), n.toByte())
        n < 0x10000 -> byteArrayOf(0x82.toByte(), (n shr 8).toByte(), n.toByte())
        else -> byteArrayOf(0x83.toByte(), (n shr 16).toByte(), (n shr 8).toByte(), n.toByte())
    }
}

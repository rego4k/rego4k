package rego4k.stdlib.go.asn1

import rego4k.optins.Rego4kVolatile

/** A DER element: its tag byte, its content and all its bytes. */
@Rego4kVolatile class Element(val tag: Int, val content: ByteArray, val bytes: ByteArray) {
    val isCompound: Boolean get() = tag and 0x20 != 0
}

/** The tag bytes of the universal types. They are not `const`: the compiler copies a `const`, and then the check for unused code finds no use of `Tags`. */
@Rego4kVolatile object Tags {
    val BOOLEAN = 0x01
    val INTEGER = 0x02
    val BIT_STRING = 0x03
    val OCTET_STRING = 0x04
    val NULL = 0x05
    val OBJECT_IDENTIFIER = 0x06
    val UTF8_STRING = 0x0c
    val NUMERIC_STRING = 0x12
    val PRINTABLE_STRING = 0x13
    val T61_STRING = 0x14
    val IA5_STRING = 0x16
    val UTC_TIME = 0x17
    val GENERALIZED_TIME = 0x18
    val BMP_STRING = 0x1e
    val SEQUENCE = 0x30
    val SET = 0x31
}

/**
 * A reader of DER elements, as the `String` of golang.org/x/crypto/cryptobyte reads them. A read gives null if the data
 * is not valid DER: a tag with a high tag number, an indefinite length, a length that is not minimal, or too few bytes.
 */
@Rego4kVolatile class DerReader(private val data: ByteArray) {
    private var offset = 0

    val isEmpty: Boolean get() = offset == data.size

    fun readElement(): Element? {
        if (data.size - offset < 2) return null
        val tag = data[offset].toInt() and 0xff
        val lengthByte = data[offset + 1].toInt() and 0xff
        if (tag and 0x1f == 0x1f) return null
        var headerLength = 2
        var length = lengthByte.toLong()
        if (lengthByte and 0x80 != 0) {
            val lengthLength = lengthByte and 0x7f
            if (lengthLength == 0 || lengthLength > 4 || data.size - offset < 2 + lengthLength) return null
            length = 0
            for (i in 0 until lengthLength) length = (length shl 8) or (data[offset + 2 + i].toLong() and 0xff)
            // A long form must be minimal: a length of at least 128, without a leading zero byte.
            if (length < 128 || length shr ((lengthLength - 1) * 8) == 0L) return null
            headerLength = 2 + lengthLength
        }
        if (length > data.size - offset - headerLength) return null
        val end = offset + headerLength + length.toInt()
        val element = Element(tag, data.copyOfRange(offset + headerLength, end), data.copyOfRange(offset, end))
        offset = end
        return element
    }

    /** cryptobyte's `PeekASN1Tag`: true if the next element has the [tag] byte. */
    fun peek(tag: Int): Boolean = offset < data.size && data[offset].toInt() and 0xff == tag

    /** The content of the next element, if it has the [tag]. */
    fun read(tag: Int): ByteArray? = readElement()?.takeIf { it.tag == tag }?.content
}

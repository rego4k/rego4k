package rego4k.stdlib.go.asn1

import rego4k.optins.Rego4kVolatile

/**
 * A reader of the fields of a struct in DER, as Go's `asn1.Unmarshal` reads them, with the errors of Go.
 * Each read is one field. A field after the last element is "sequence truncated", unless it is optional.
 * A struct can have more elements than fields: Go ignores them.
 */
@Rego4kVolatile class Fields(private val bytes: ByteArray) {
    private var offset = 0

    /** The offset after the last field, as `asn1.Unmarshal` gives the rest. */
    val end: Int get() = offset

    /** A tag and a length, as encoding/asn1's `tagAndLength`. Its text is the text of Go's `%+v`. */
    private class TagAndLength(val cls: Int, val tag: Int, val length: Int, val isCompound: Boolean) {
        /** Tells if the element has the [tag] byte. Each element matches a null tag, as a field of type `RawValue`. */
        fun matches(tag: Int?): Boolean = tag == null || cls == tag shr 6 && this.tag == tag and 0x1f && isCompound == (tag and 0x20 != 0)

        override fun toString() = "{class:$cls tag:$tag length:$length isCompound:$isCompound}"
    }

    /**
     * The next field: an element with the [tag] byte, or of any tag if [tag] is null. A [typeName] and the
     * [params] of the field are in the error for another tag, as in Go. A struct type has the tag SEQUENCE.
     */
    fun read(tag: Int?, typeName: String, params: String = NO_PARAMS): Element {
        if (offset == bytes.size) throw Asn1Error.syntax("sequence truncated")
        val (t, contentStart) = tagAndLength()
        if (!t.matches(tag)) throw Asn1Error.structural("tags don't match (${tag!! and 0x1f} vs $t) $params $typeName @$contentStart")
        return take(t, contentStart)
    }

    /** An optional field: null if no element is left, or if the next element does not have the [tag] byte. */
    fun readOptional(tag: Int?): Element? {
        if (offset == bytes.size) return null
        val (t, contentStart) = tagAndLength()
        return if (t.matches(tag)) take(t, contentStart) else null
    }

    /**
     * The rest of the elements, as encoding/asn1's `parseSequenceOf` reads the content of a SEQUENCE OF or a SET OF.
     * First it checks the tag and the length of each element. Each element must have the [tag] byte, or any tag if [tag] is null.
     */
    fun elements(tag: Int?): List<Element> {
        val start = offset
        var count = 0
        while (offset < bytes.size) {
            val (t, contentStart) = tagAndLength()
            if (!t.matches(tag)) throw Asn1Error.structural("sequence tag mismatch")
            if (t.length > bytes.size - contentStart) throw Asn1Error.syntax("truncated sequence")
            offset = contentStart + t.length
            count++
        }
        offset = start
        return List(count) { read(tag, "") }
    }

    private fun take(t: TagAndLength, contentStart: Int): Element {
        if (t.length > bytes.size - contentStart) throw Asn1Error.syntax("data truncated")
        val end = contentStart + t.length
        val element = Element(bytes[offset].toInt() and 0xff, bytes.copyOfRange(contentStart, end), bytes.copyOfRange(offset, end))
        offset = end
        return element
    }

    /** encoding/asn1's `parseTagAndLength` at the offset: the tag and the length, and the offset of the content. */
    private fun tagAndLength(): Pair<TagAndLength, Int> {
        var i = offset
        val first = bytes[i++].toInt() and 0xff
        var tag = first and 0x1f
        if (tag == 0x1f) {
            tag = 0
            var shifted = 0
            while (true) {
                if (i >= bytes.size) throw Asn1Error.syntax("truncated base 128 integer")
                if (shifted == 5) throw Asn1Error.structural("base 128 integer too large")
                val b = bytes[i++].toInt() and 0xff
                if (shifted == 0 && b == 0x80) throw Asn1Error.syntax("integer is not minimally encoded")
                tag = (tag shl 7) or (b and 0x7f)
                shifted++
                if (b and 0x80 == 0) break
            }
            if (tag < 0x1f) throw Asn1Error.syntax("non-minimal tag")
        }
        if (i >= bytes.size) throw Asn1Error.syntax("truncated tag or length")
        val lengthByte = bytes[i++].toInt() and 0xff
        var length = lengthByte
        if (lengthByte and 0x80 != 0) {
            val count = lengthByte and 0x7f
            if (count == 0) throw Asn1Error.syntax("indefinite length found (not DER)")
            length = 0
            repeat(count) {
                if (i >= bytes.size) throw Asn1Error.syntax("truncated tag or length")
                if (length >= 1 shl 23) throw Asn1Error.structural("length too large")
                length = (length shl 8) or (bytes[i++].toInt() and 0xff)
                if (length == 0) throw Asn1Error.structural("superfluous leading zeros in length")
            }
            if (length < 0x80) throw Asn1Error.structural("non-minimal length")
        }
        return TagAndLength(first shr 6, tag, length, first and 0x20 != 0) to i
    }

    companion object {
        /** Go's `%+v` of the parameters of a field without a tag in the struct. */
        const val NO_PARAMS = "{optional:false explicit:false application:false private:false defaultValue:<nil> tag:<nil> " +
            "stringType:0 timeType:0 set:false omitEmpty:false}"
    }
}

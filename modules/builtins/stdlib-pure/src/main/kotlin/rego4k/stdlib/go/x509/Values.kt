package rego4k.stdlib.go.x509

import rego4k.stdlib.go.asn1.Asn1Error
import rego4k.stdlib.go.asn1.BitString
import rego4k.stdlib.go.asn1.DerReader
import rego4k.stdlib.go.asn1.Element
import rego4k.stdlib.go.asn1.Tags
import rego4k.stdlib.go.asn1.asn1String
import rego4k.stdlib.go.asn1.bmpUnits
import rego4k.stdlib.go.asn1.generalizedTime
import rego4k.stdlib.go.asn1.isNumeric
import rego4k.stdlib.go.asn1.isPrintable
import rego4k.stdlib.go.asn1.isUtf8
import rego4k.stdlib.go.asn1.orNull
import rego4k.stdlib.go.asn1.parseBitString
import rego4k.stdlib.go.asn1.parseBoolean
import rego4k.stdlib.go.asn1.parseInt64
import rego4k.stdlib.go.asn1.parseOid
import rego4k.stdlib.go.asn1.utcTime
import rego4k.values.Arr
import rego4k.values.Bool
import rego4k.values.Null
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value
import java.util.Base64
import rego4k.optins.Rego4kVolatile

/** An error of crypto/x509, with the message of Go. */
@Rego4kVolatile class X509Error(message: String) : Exception(message)

// The JSON of Go's encoding/json for the values of crypto/x509: a []byte is base64, an OID is a list of numbers,
// a time is RFC 3339 text, a BitString and a RawValue are objects.

/** A list as JSON: null if it is empty, as Go's encoding/json writes a nil slice. */
@Rego4kVolatile fun list(values: List<Value>): Value = if (values.isEmpty()) Null else Arr(values)

@Rego4kVolatile fun bytesValue(b: ByteArray): Value = Str(Base64.getEncoder().encodeToString(b))

@Rego4kVolatile fun oidValue(oid: List<Int>): Value = Arr(oid.map { Num(it) })

private fun BitString.toValue(): Value = Obj.of("Bytes" to bytesValue(bytes), "BitLength" to Num(bitLength))

private val stringTags = setOf(Tags.T61_STRING, Tags.PRINTABLE_STRING, Tags.UTF8_STRING, Tags.BMP_STRING, Tags.IA5_STRING, Tags.NUMERIC_STRING)

/**
 * crypto/x509's `readASN1Any`: the next value of an attribute of a name, as cryptobyte reads it. An element of another tag,
 * also a compound element, becomes a `RawValue`. It throws an [X509Error] with the message of Go.
 */
@Rego4kVolatile fun x509Value(der: DerReader): Value {
    val element = der.readElement() ?: throw X509Error("invalid ASN.1 element")
    val content = element.content
    return when (element.tag) {
        in stringTags -> Str(x509String(element.tag, content))
        Tags.INTEGER -> Num(orNull { parseInt64(content) } ?: throw X509Error("invalid ASN.1 integer"))
        Tags.BIT_STRING -> (orNull { parseBitString(content) } ?: throw X509Error("invalid ASN.1 BIT STRING")).toValue()
        Tags.OCTET_STRING -> bytesValue(content)
        Tags.OBJECT_IDENTIFIER -> oidValue(orNull { parseOid(content) } ?: throw X509Error("invalid ASN.1 OBJECT IDENTIFIER"))
        Tags.UTC_TIME -> Str(utcTime(content) ?: throw X509Error("x509: malformed UTCTime"))
        Tags.GENERALIZED_TIME -> Str(generalizedTime(content, false) ?: throw X509Error("x509: malformed GeneralizedTime"))
        Tags.BOOLEAN -> Bool(orNull { parseBoolean(content) } ?: throw X509Error("invalid ASN.1 BOOLEAN"))
        Tags.NULL -> Null
        else -> Obj.of(
            "Class" to Num(element.tag shr 6), "Tag" to Num(element.tag and 0x1f), "IsCompound" to Bool(element.isCompound),
            "Bytes" to bytesValue(content), "FullBytes" to bytesValue(element.bytes),
        )
    }
}

/** crypto/x509's `parseASN1String`. A T61String is Latin-1. A BMPString cannot have surrogates or noncharacters. */
private fun x509String(tag: Int, value: ByteArray): String = when (tag) {
    Tags.T61_STRING -> String(value, Charsets.ISO_8859_1)
    Tags.PRINTABLE_STRING -> if (value.all(::isPrintable)) String(value, Charsets.US_ASCII) else throw X509Error("invalid PrintableString")
    Tags.UTF8_STRING -> if (isUtf8(value)) String(value, Charsets.UTF_8) else throw X509Error("invalid UTF-8 string")
    Tags.BMP_STRING -> {
        val units = bmpUnits(value) ?: throw X509Error("invalid BMPString")
        if (units.any { it == 0xfffe || it == 0xffff || it in 0xfdd0..0xfdef || it in 0xd800..0xdfff }) throw X509Error("invalid BMPString")
        String(CharArray(units.size) { units[it].toChar() })
    }
    Tags.IA5_STRING -> if (value.all { it >= 0 }) String(value, Charsets.US_ASCII) else throw X509Error("invalid IA5String")
    else -> if (value.all(::isNumeric)) String(value, Charsets.US_ASCII) else throw X509Error("invalid NumericString")
}

/**
 * The value of an `any` field, as Go's encoding/asn1 reads it into an attribute of a certificate request.
 * A compound element and an element of another tag become null. It throws an [Asn1Error] if the element is not valid.
 */
@Rego4kVolatile fun asn1Value(element: Element): Value {
    val content = element.content
    fun time(text: String?): Value = Str(text ?: throw Asn1Error.syntax("invalid time"))
    return when (element.tag) {
        in stringTags -> Str(asn1String(element.tag, content))
        Tags.BOOLEAN -> Bool(parseBoolean(content))
        Tags.INTEGER -> Num(parseInt64(content))
        Tags.BIT_STRING -> parseBitString(content).toValue()
        Tags.OBJECT_IDENTIFIER -> oidValue(parseOid(content))
        Tags.UTC_TIME -> time(utcTime(content))
        Tags.GENERALIZED_TIME -> time(generalizedTime(content, true))
        Tags.OCTET_STRING -> bytesValue(content)
        else -> Null
    }
}

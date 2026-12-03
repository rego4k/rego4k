package rego4k.stdlib.go.x509

import rego4k.stdlib.go.asn1.DerReader
import rego4k.stdlib.go.asn1.Tags
import rego4k.stdlib.go.asn1.orNull
import rego4k.stdlib.go.asn1.parseOid
import rego4k.values.Arr
import rego4k.values.Null
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value
import rego4k.optins.Rego4kVolatile

/** The list fields of a `pkix.Name`, by N of the attribute type 2.5.4.N. */
private val listFields = mapOf(
    6 to "Country", 10 to "Organization", 11 to "OrganizationalUnit", 7 to "Locality", 8 to "Province", 9 to "StreetAddress", 17 to "PostalCode",
)

/**
 * The JSON of the `pkix.Name` of a DER Name, as crypto/x509's `parseName` and `Name.FillFromRDNSequence` make it.
 * `Names` has all the attributes. The other fields have only the attributes with a string value. It throws an [X509Error].
 */
@Rego4kVolatile fun nameValue(der: ByteArray): Value {
    val names = ArrayList<Value>()
    val lists = HashMap<String, MutableList<Value>>()
    var commonName = ""
    var serialNumber = ""
    val rdns = DerReader(DerReader(der).read(Tags.SEQUENCE) ?: throw X509Error("x509: invalid RDNSequence"))
    while (!rdns.isEmpty) {
        val set = DerReader(rdns.read(Tags.SET) ?: throw X509Error("x509: invalid RDNSequence"))
        while (!set.isEmpty) {
            val atv = DerReader(set.read(Tags.SEQUENCE) ?: throw X509Error("x509: invalid RDNSequence: invalid attribute"))
            val type = atv.read(Tags.OBJECT_IDENTIFIER)?.let { orNull { parseOid(it) } }
                ?: throw X509Error("x509: invalid RDNSequence: invalid attribute type")
            val value = try { x509Value(atv) } catch (e: X509Error) { throw X509Error("x509: invalid RDNSequence: invalid attribute value: ${e.message}") }
            names += Obj.of("Type" to oidValue(type), "Value" to value)
            if (value !is Str || type.size != 4 || type[0] != 2 || type[1] != 5 || type[2] != 4) continue
            when (type[3]) {
                3 -> commonName = value.value
                5 -> serialNumber = value.value
                else -> listFields[type[3]]?.let { lists.getOrPut(it) { ArrayList() } += value }
            }
        }
    }
    val fields = listFields.values.map { field -> field to (lists[field]?.let { Arr(it) } ?: Null) }
    return Obj.of(*fields.toTypedArray(), "SerialNumber" to Str(serialNumber), "CommonName" to Str(commonName),
        "Names" to if (names.isEmpty()) Null else Arr(names), "ExtraNames" to Null)
}

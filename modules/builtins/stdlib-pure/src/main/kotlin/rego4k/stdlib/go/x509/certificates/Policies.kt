package rego4k.stdlib.go.x509.certificates

import java.math.BigInteger
import rego4k.stdlib.go.asn1.DerReader
import rego4k.stdlib.go.asn1.Tags
import rego4k.stdlib.go.x509.X509Error
import rego4k.optins.Rego4kVolatile

/**
 * crypto/x509's `parseCertificatePoliciesExtension`: the DER of the OID of each policy. An OID must not occur two times,
 * and its components must be minimal (`newOIDFromDER`). A component can be larger than 64 bits.
 */
@Rego4kVolatile fun parseCertificatePolicies(value: ByteArray): List<ByteArray> {
    fun invalid(): Nothing = throw X509Error("x509: invalid certificate policies")
    val policies = DerReader(DerReader(value).read(Tags.SEQUENCE) ?: invalid())
    val oids = ArrayList<ByteArray>()
    while (!policies.isEmpty) {
        val oid = policies.read(Tags.SEQUENCE)?.let { DerReader(it).read(Tags.OBJECT_IDENTIFIER) } ?: invalid()
        if (oids.any { it.contentEquals(oid) } || !validOid(oid)) invalid()
        oids += oid
    }
    return oids
}

/** crypto/x509's `newOIDFromDER`: the last byte ends a component, and no component starts with the byte 0x80. */
private fun validOid(der: ByteArray): Boolean =
    der.isNotEmpty() && der.last() >= 0 && der.indices.none { i -> der[i] == 0x80.toByte() && (i == 0 || der[i - 1] >= 0) }

/**
 * Go's `OID.String`: the dotted text of the DER of an OID. A component without its last byte is not in the text.
 * The first number holds the first two components.
 */
@Rego4kVolatile fun oidText(der: ByteArray): String {
    val components = ArrayList<String>()
    var value = BigInteger.ZERO
    for (b in der) {
        value = value.shiftLeft(7).or(BigInteger.valueOf((b.toInt() and 0x7f).toLong()))
        if (b < 0) continue
        if (components.isEmpty()) {
            val eighty = BigInteger.valueOf(80)
            if (value < eighty) components += listOf((value.toInt() / 40).toString(), (value.toInt() % 40).toString())
            else components += listOf("2", (value - eighty).toString())
        } else {
            components += value.toString()
        }
        value = BigInteger.ZERO
    }
    return components.joinToString(".")
}

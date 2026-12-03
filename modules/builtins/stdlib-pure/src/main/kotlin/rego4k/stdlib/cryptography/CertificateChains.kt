package rego4k.stdlib.cryptography

import java.time.Instant
import rego4k.builtins.*
import rego4k.values.*
import rego4k.stdlib.time.Clock
import rego4k.stdlib.go.x509.certificates.Certificate
import rego4k.stdlib.go.x509.verification.CertPool
import rego4k.stdlib.go.x509.verification.VerifyOptions
import rego4k.stdlib.go.x509.verification.verify
import rego4k.optins.Rego4kVolatile

/** The names of OPA for Go's `x509.ExtKeyUsage`. The position of a name is its Go value. */
private val extKeyUsages = listOf(
    "KeyUsageAny", "KeyUsageServerAuth", "KeyUsageClientAuth", "KeyUsageCodeSigning", "KeyUsageEmailProtection",
    "KeyUsageIPSECEndSystem", "KeyUsageIPSECTunnel", "KeyUsageIPSECUser", "KeyUsageTimeStamping", "KeyUsageOCSPSigning",
    "KeyUsageMicrosoftServerGatedCrypto", "KeyUsageNetscapeServerGatedCrypto", "KeyUsageMicrosoftCommercialCodeSigning",
    "KeyUsageMicrosoftKernelCodeSigning",
)

/**
 * OPA's `extractVerifyOpts`: the Go `x509.VerifyOptions` of the options of
 * `crypto.x509.parse_and_verify_certificates_with_options`. A key that is not a string has no effect. The errors have
 * OPA's messages. Without `CurrentTime`, the time is the time of the query of the [clock], as Go uses the time of the call.
 */
@Rego4kVolatile fun verifyOptions(options: Obj, clock: Clock): VerifyOptions {
    var dnsName = ""
    var currentTime: Instant? = null
    val keyUsages = ArrayList<Int>()
    for ((key, value) in options.entries) {
        when ((key as? Str ?: continue).value) {
            "DNSName" -> dnsName = (value as? Str ?: throw BuiltinException("'DNSName' should be a string")).value.trim('"')
            "CurrentTime" -> {
                val n = value as? Num ?: throw BuiltinException("'CurrentTime' should be a number")
                val nanos = n.toInt64OrNull() ?: throw BuiltinException("'CurrentTime' should be a valid int64 number")
                currentTime = Instant.ofEpochSecond(Math.floorDiv(nanos, 1_000_000_000L), Math.floorMod(nanos, 1_000_000_000L))
            }
            "MaxConstraintComparisons" -> {
                val n = value as? Num ?: throw BuiltinException("'MaxConstraintComparisons' should be a number")
                n.toInt64OrNull() ?: throw BuiltinException("'MaxConstraintComparisons' should be a valid number")
            }
            "KeyUsages" -> {
                val items = when (value) {
                    is Arr -> value.items
                    is SetV -> value.toList()
                    else -> throw BuiltinException("'KeyUsages' should be an Array or Set")
                }
                val names = items.mapNotNull { (it as? Str)?.value?.trim('"') }
                val invalid = names.filter { it !in extKeyUsages }
                if (invalid.isNotEmpty()) throw BuiltinException("invalid entries for 'KeyUsages' found: [${invalid.joinToString(" ")}]")
                names.mapTo(keyUsages) { extKeyUsages.indexOf(it) }
            }
            else -> throw BuiltinException("invalid key option")
        }
    }
    return VerifyOptions(dnsName, currentTime ?: clock.now(), keyUsages)
}

/**
 * OPA's `verifyX509CertificateChain`: the first chain of Go's `Verify`, or null if the chain is not valid. [certs] has
 * the root first, then the intermediates, then the leaf. It must have at least two certificates.
 */
@Rego4kVolatile fun verifyCertificateChain(certs: List<Certificate>, options: VerifyOptions): List<Certificate>? {
    if (certs.size < 2) return null
    return verify(certs.last(), CertPool(certs.take(1)), CertPool(certs.subList(1, certs.size - 1)), options).firstOrNull()
}

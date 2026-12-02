package rego4k.stdlib.cryptography

import java.security.cert.X509Certificate
import java.time.Instant
import java.util.Date
import rego4k.builtins.*
import rego4k.values.*

/**
 * The options of `crypto.x509.parse_and_verify_certificates_with_options` (OPA's `extractVerifyOpts`), as Go's
 * `x509.VerifyOptions`. This port does not check name constraints, so it ignores `MaxConstraintComparisons`.
 */
internal class VerifyOptions(val dnsName: String, val currentTime: Date?, val keyUsages: List<String>) {
    companion object {
        /** The names of OPA for Go's `x509.ExtKeyUsage`, with their object identifiers. */
        private val extKeyUsages = mapOf(
            "KeyUsageAny" to "2.5.29.37.0",
            "KeyUsageServerAuth" to "1.3.6.1.5.5.7.3.1",
            "KeyUsageClientAuth" to "1.3.6.1.5.5.7.3.2",
            "KeyUsageCodeSigning" to "1.3.6.1.5.5.7.3.3",
            "KeyUsageEmailProtection" to "1.3.6.1.5.5.7.3.4",
            "KeyUsageIPSECEndSystem" to "1.3.6.1.5.5.7.3.5",
            "KeyUsageIPSECTunnel" to "1.3.6.1.5.5.7.3.6",
            "KeyUsageIPSECUser" to "1.3.6.1.5.5.7.3.7",
            "KeyUsageTimeStamping" to "1.3.6.1.5.5.7.3.8",
            "KeyUsageOCSPSigning" to "1.3.6.1.5.5.7.3.9",
            "KeyUsageMicrosoftServerGatedCrypto" to "1.3.6.1.4.1.311.10.3.3",
            "KeyUsageNetscapeServerGatedCrypto" to "2.16.840.1.113730.4.1",
            "KeyUsageMicrosoftCommercialCodeSigning" to "1.3.6.1.4.1.311.2.1.22",
            "KeyUsageMicrosoftKernelCodeSigning" to "1.3.6.1.4.1.311.61.1.1",
        )
        const val ANY = "2.5.29.37.0"
        const val SERVER_AUTH = "1.3.6.1.5.5.7.3.1"
        private val serverGatedCrypto = setOf("1.3.6.1.4.1.311.10.3.3", "2.16.840.1.113730.4.1")

        /** OPA's `extractVerifyOpts`. A key that is not a string has no effect. The errors have OPA's messages. */
        fun of(options: Obj): VerifyOptions {
            var dnsName = ""
            var currentTime: Date? = null
            val keyUsages = ArrayList<String>()
            for ((key, value) in options.entries) {
                when ((key as? Str ?: continue).value) {
                    "DNSName" -> dnsName = (value as? Str ?: throw BuiltinException("'DNSName' should be a string")).value.trim('"')
                    "CurrentTime" -> {
                        val n = value as? Num ?: throw BuiltinException("'CurrentTime' should be a number")
                        val nanos = n.toInt64OrNull() ?: throw BuiltinException("'CurrentTime' should be a valid int64 number")
                        currentTime = Date(Math.floorDiv(nanos, 1_000_000L))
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
                        names.mapTo(keyUsages) { extKeyUsages.getValue(it) }
                    }
                    else -> throw BuiltinException("invalid key option")
                }
            }
            return VerifyOptions(dnsName, currentTime, keyUsages)
        }

        /** Go's rule for one usage: a certificate without usages, or with the usage "any", allows each usage. */
        private fun allows(cert: X509Certificate, usage: String): Boolean {
            val usages = cert.extendedKeyUsage ?: return true
            return ANY in usages || usage in usages || (usage == SERVER_AUTH && usages.any { it in serverGatedCrypto })
        }

        /**
         * Go's `Certificate.Verify` for a chain with the leaf first and the root last: each certificate is valid at
         * the time, each is signed by the next, the leaf matches the DNS name, and one requested usage is allowed by
         * each certificate. Without requested usages, Go requests server authentication. Without a time in the [options],
         * the time is the [timestamp] of the query.
         */
        fun verify(chain: List<X509Certificate>, options: VerifyOptions, timestamp: Instant): Boolean = try {
            val time = options.currentTime ?: Date.from(timestamp)
            chain.forEachIndexed { i, cert ->
                cert.checkValidity(time)
                cert.verify(chain.getOrElse(i + 1) { cert }.publicKey)
            }
            val usages = options.keyUsages.ifEmpty { listOf(SERVER_AUTH) }
            (options.dnsName.isEmpty() || matchesHostname(chain.first(), options.dnsName)) &&
                (ANY in usages || usages.any { usage -> chain.all { allows(it, usage) } })
        } catch (e: java.security.GeneralSecurityException) {
            false
        }

        /** Go's `VerifyHostname` for a DNS name: a DNS name of the certificate matches, and `*` matches one label on the left. */
        private fun matchesHostname(cert: X509Certificate, host: String): Boolean {
            val names = cert.subjectAlternativeNames?.filter { it[0] == 2 }?.map { (it[1] as String).lowercase() } ?: return false
            val h = host.lowercase().removeSuffix(".")
            return names.any { name ->
                if (name.startsWith("*.")) h.substringAfter('.', "") == name.substring(2) && !h.startsWith(".")
                else name == h
            }
        }
    }
}

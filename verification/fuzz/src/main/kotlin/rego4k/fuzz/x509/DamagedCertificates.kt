package rego4k.fuzz.x509

import rego4k.errors.RegoException
import rego4k.fuzz.FuzzCase
import rego4k.fuzz.caseYaml
import rego4k.fuzz.comparison.Outcome
import rego4k.fuzz.engines.OpaEval
import rego4k.fuzz.engines.REGO
import rego4k.fuzz.quoted
import rego4k.fuzz.targets.Case
import rego4k.fuzz.targets.Examiner
import rego4k.fuzz.targets.Target
import rego4k.fuzz.targets.Verdict
import rego4k.values.Obj
import rego4k.values.Str
import java.io.File
import java.util.Base64
import kotlin.random.Random

/**
 * The X.509 parser of rego4k (the port of Go's crypto/x509 in `rego4k-builtins-stdlib-pure`) must not crash on a
 * damaged or edge-case certificate: it gives a value or a clean builtin error, never an exception, an endless loop or a
 * use of all the memory. The target feeds the parser through the `crypto.x509.*` and `crypto.parse_private_keys`
 * builtins.
 *
 * It mutates valid certificates: it flips bytes, truncates, inserts bytes, zeroes a region, or makes random bytes.
 * The seeds are a sample of the certificates of x509-limbo (`certificates.txt`) and a certificate request and an RSA key.
 * The parser runs through a builtin, so an exception that is not a [RegoException] escapes, and the fuzzer records it as
 * a crash. A case that takes more than the time limit is a fault too.
 *
 * Where the input is comparable, the target also compares the result with `opa eval`: rego4k and OPA must agree whether
 * the parser accepts the input (`DISPOSITION`). It does not compare the fields of a parsed certificate, because the JSON
 * of rego4k differs from Go's in some rare fields (see `HANDOFF.md`, "x509 output"). It compares the disposition only for
 * the certificate parsers. For the key builtins, rego4k skips an invalid key block where OPA gives Go's error (a
 * documented difference), so the target only checks that they do not crash.
 */
class DamagedCertificates(private val opa: File) : Target<CertCase> {
    override val name = "x509/damaged"
    override val code = listOf("rego4k.stdlib.go.x509", "rego4k.stdlib.go.asn1", "rego4k.stdlib.cryptography", "rego4k.stdlib.keys")
    override val gateCount = 1000

    override fun cases(seed: Long, index: Int): List<CertCase> {
        val r = Random(seed * 1_000_003 + index)
        val builtin = BUILTINS[r.nextInt(BUILTINS.size)]
        val der = mutate(seeds[r.nextInt(seeds.size)], r)
        return listOf(CertCase("x$seed-$index/damaged", der, pem = r.nextInt(4) == 0, builtin))
    }

    override fun examiner() = object : Examiner<CertCase> {
        private val policy = REGO.compileModules(emptyList())
        private val oracle = OpaEval(opa)

        override fun examine(case: CertCase): Verdict {
            // A builtin error makes the call undefined, so a clean error gives no solution. An exception in the parser
            // that is not a BuiltinException becomes an eval_internal_error (see callBuiltin). Both mean the parser
            // crashed, so this re-throws it, and the fuzzer records a fault with its stack.
            val rego4kAccepts = try {
                policy.query(case.query, Obj.of("cert" to Str(case.cert))).isNotEmpty()
            } catch (e: RegoException) {
                if (e.code == RegoException.INTERNAL) throw e
                false
            }
            // The key builtins skip an invalid block where OPA errors, a documented difference. Only check no crash.
            if (case.builtin !in CERT_BUILTINS) return Verdict.Holds
            val opaResult = oracle.eval(case.fuzzCase)
            if (opaResult is Outcome.Unsupported) return Verdict.Skipped("opa eval cannot run the case: ${opaResult.reason.substringBefore(':')}")
            val opaAccepts = opaResult is Outcome.Solutions && opaResult.rows.isNotEmpty()
            if (rego4kAccepts == opaAccepts) return Verdict.Holds
            return Fault(case, rego4kAccepts)
        }

        override fun close() = oracle.close()
    }

    /** The forms of [case] with bytes removed, so the shrinker can make a crashing certificate smaller. */
    override fun smaller(case: CertCase): Sequence<CertCase> = sequence {
        val der = case.der
        if (der.isEmpty()) return@sequence
        yield(case.with(der.copyOf(der.size / 2)))
        yield(case.with(der.copyOf(der.size - 1)))
        yield(case.with(der.copyOfRange(1, der.size)))
    }

    private fun CertCase.with(der: ByteArray) = CertCase(name, der, pem, builtin)

    /** The [der] bytes after one random change, or random bytes. A probability keeps the bytes, so a valid seed also runs. */
    private fun mutate(der: ByteArray, r: Random): ByteArray = when (r.nextInt(8)) {
        0 -> der
        1 -> der.copyOf().also { repeat(1 + r.nextInt(4)) { _ -> if (it.isNotEmpty()) it[r.nextInt(it.size)] = r.nextInt(256).toByte() } }
        2 -> der.copyOf(r.nextInt(der.size + 1))
        3 -> der + ByteArray(1 + r.nextInt(16)) { r.nextInt(256).toByte() }
        4 -> {
            val at = r.nextInt(der.size + 1)
            der.copyOfRange(0, at) + ByteArray(1 + r.nextInt(8)) { r.nextInt(256).toByte() } + der.copyOfRange(at, der.size)
        }
        5 -> der.copyOf().also { if (it.isNotEmpty()) { val a = r.nextInt(it.size); for (i in a until minOf(it.size, a + 1 + r.nextInt(8))) it[i] = 0 } }
        6 -> der.copyOf().also { if (it.isNotEmpty()) { val a = r.nextInt(it.size); for (i in a until minOf(it.size, a + 1 + r.nextInt(8))) it[i] = 0xFF.toByte() } }
        else -> ByteArray(r.nextInt(513)) { r.nextInt(256).toByte() }
    }

    private companion object {
        val BUILTINS = listOf("crypto.x509.parse_certificates", "crypto.x509.parse_certificate_request", "crypto.x509.parse_rsa_private_key", "crypto.parse_private_keys")

        /** The builtins whose disposition the target compares with OPA: the parsers of the Go port of crypto/x509. */
        val CERT_BUILTINS = setOf("crypto.x509.parse_certificates", "crypto.x509.parse_certificate_request")

        /** The seed certificates: the sample of x509-limbo, a certificate request and an RSA private key (DER bytes). */
        val seeds: List<ByteArray> = run {
            val certs = DamagedCertificates::class.java.getResource("certificates.txt")!!.readText()
                .lineSequence().filter { it.isNotBlank() && !it.startsWith("#") }.map { Base64.getDecoder().decode(it) }
            (certs + listOf(CSR, RSA_KEY).map { Base64.getDecoder().decode(it) }).toList()
        }

        const val CSR = "MIHKMHECAQAwDzENMAsGA1UEAwwEZnV6ejBZMBMGByqGSM49AgEGCCqGSM49AwEHA0IABM9RcZVEuB6/k9oDd15hyU8ay8GHqu4zx3b7BkI1cAWlIs7g9BJlf+aXp9FWjDXNdZcFLYqVWr2yM/s5J+WWGhugADAKBggqhkjOPQQDAgNJADBGAiEA2yxoMGhwkoPHzYtlEfbnssKzCJf3+Ffwv4myf37bcDgCIQDWTUPk3g/6WkUKO04kc7Ba/D+dACvQxwzMxJWGzQKbfw=="
        const val RSA_KEY = "MIIBOgIBAAJBANZcJb+wO4EzYpcluKqiv4mR2mFfxGMgyRbN1uktuO9JPh4m0CaStbyQVyffxuvKs6Rvy7PBGvEv84xsKFHqdasCAwEAAQJAIMOK3YaxQak5+4I/fI1Nm1hYuaNqoAAl3D9wBsn/R0tx/ZyL7aWSz70zBKBjl5ZydNwFRP9O5vx+1WRzfBZQCQIhAO3cLlTduHE7Ag0az2usGjw2YQmRf9QlDELj3CmrG1QNAiEA5rUqdNbiE4GUwuMJ3AdjIZppYOqNcAnFi1lHXbvY6pcCIQCGSMLjaJVDX6Pl0Bf/2papHa4k377B/vRwIwHdiFsSVQIgQWDdozax4m06RvAn/x5ozUEA0+IkKrfaL18hhkKRegkCIBVvSr2Gw31fRgivzv0e1uZ9Axd1tpFyT1QYsOL06ttF"
    }
}

/**
 * A certificate for the parser, as the [der] bytes. [pem] wraps the base64 of the bytes in a PEM block. [builtin] is the
 * `crypto` builtin that parses it, for example `crypto.x509.parse_certificates`.
 */
class CertCase(override val name: String, val der: ByteArray, val pem: Boolean, val builtin: String) : Case {
    /** The input of the parser: the base64 of the bytes, or a PEM block of it. */
    val cert: String = Base64.getEncoder().encodeToString(der).let { if (pem) "-----BEGIN ${pemType()}-----\n$it\n-----END ${pemType()}-----\n" else it }

    val query get() = "x := $builtin(input.cert)"
    val fuzzCase get() = FuzzCase(name, emptyList(), query, "{\"cert\": ${quoted(cert)}}", "{}")

    override val size get() = der.size
    override val text get() = "cases:\n" + caseYaml(fuzzCase, listOf("the parser must not crash; rego4k and opa eval must agree whether it accepts the input"))

    /** The type of the PEM block for the [builtin]. */
    private fun pemType() = when (builtin) {
        "crypto.x509.parse_certificate_request" -> "CERTIFICATE REQUEST"
        "crypto.x509.parse_rsa_private_key" -> "RSA PRIVATE KEY"
        "crypto.parse_private_keys" -> "PRIVATE KEY"
        else -> "CERTIFICATE"
    }
}

/** rego4k accepts the input but opa does not, or the other way round. The two parsers do not agree on a damaged certificate. */
private fun Fault(case: CertCase, rego4kAccepts: Boolean): Verdict.Broken = object : Verdict.Broken {
    override val kind = "DISPOSITION"
    override val signature = "the parsers do not agree whether ${case.builtin} accepts the input"
    override val outcomes = "rego4k accepts: $rego4kAccepts\nopa accepts: ${!rego4kAccepts}"
    override val reproduction = case.text + "  # rego4k accepts: $rego4kAccepts, opa accepts: ${!rego4kAccepts}\n"
}

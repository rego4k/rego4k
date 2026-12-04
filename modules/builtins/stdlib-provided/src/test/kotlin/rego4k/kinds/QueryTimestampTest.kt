package rego4k.kinds

import rego4k.Rego
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.builtins.Builtins
import rego4k.builtins.contexts.ProvidedValues
import rego4k.errors.RegoException
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import rego4k.values.*
import java.time.Instant
import java.time.InstantSource
import rego4k.re2.Re2Engine

/**
 * The timestamp of a query is a provided value: `Rego` reads it from its `InstantSource` one time for each query, and the
 * query records it if a builtin reads it.
 */
class QueryTimestampTest {
    private val timestamp = Instant.parse("2026-12-01T10:15:30.123456789Z")

    private fun rego(timestamp: Instant) = Rego(Builtins.stdlib.pure(Re2Engine) + Builtins.stdlib.provided, clock = InstantSource.fixed(timestamp), pure = true).compile(emptyMap())

    @Test
    fun `the same query with a fixed timestamp gives the same result each time`() {
        val query = rego(timestamp).prepare("x := [time.now_ns(), time.date(time.now_ns()), time.clock(time.now_ns())]")
        val expected = Arr(listOf(Num(1_796_120_130_123_456_789L), Arr(listOf(Num(2026), Num(12), Num(1))), Arr(listOf(Num(10), Num(15), Num(30)))))
        repeat(3) { assertEquals(expected, query.eval().single()["x"]) }
    }

    @Test
    fun `all calls in one query give the same timestamp`() {
        var reads = 0L
        val ticks = InstantSource { Instant.ofEpochSecond(++reads) }
        val policy = Rego(Builtins.stdlib.pure(Re2Engine) + Builtins.stdlib.provided, clock = ticks).compile(emptyMap())
        assertEquals(Bool.TRUE, policy.eval("time.now_ns() == time.now_ns()"))
        assertEquals(Num(2_000_000_000L), policy.eval("time.now_ns()"))
    }

    @Test
    fun `the query records the timestamp only if a builtin reads it`() {
        val policy = rego(timestamp)
        assertEquals(ProvidedValues(time = timestamp), policy.prepare("x := time.now_ns()").result().provided)
        assertEquals(ProvidedValues(), policy.prepare("x := time.date(0)").result().provided)
        val decodeVerify = "x := io.jwt.decode_verify(\"a.b.c\", {\"secret\": \"s\", \"time\": 0})"
        assertEquals(ProvidedValues(), policy.prepare(decodeVerify).result().provided)
    }

    @Test
    fun `without Builtins provided, a builtin that reads the timestamp fails`() {
        val stdlib = Rego(Builtins.stdlib.pure(Re2Engine), pure = true).compile(emptyMap())
        val e = assertThrows<RegoException> { stdlib.query("x := time.now_ns()", strictBuiltinErrors = true) }
        assertEquals("time.now_ns: the time of the query is a provided value: add Builtins.stdlib.provided", e.message)
    }

    /** The root certificate of `TestParseAndVerifyX509CertsWithOptions` in OPA. It is valid from 2021-07-01 to 2031-06-29. */
    private val root = """
        -----BEGIN CERTIFICATE-----
        MIIBoDCCAUagAwIBAgIRAJXcMYZALXooNq/VV/grXhMwCgYIKoZIzj0EAwIwLjER
        MA8GA1UEChMIT1BBIFRlc3QxGTAXBgNVBAMTEE9QQSBUZXN0IFJvb3QgQ0EwHhcN
        MjEwNzAxMTc0MTUzWhcNMzEwNjI5MTc0MTUzWjAuMREwDwYDVQQKEwhPUEEgVGVz
        dDEZMBcGA1UEAxMQT1BBIFRlc3QgUm9vdCBDQTBZMBMGByqGSM49AgEGCCqGSM49
        AwEHA0IABFqhdZA5LjsJgzsBvhgzfayZFOk+C7PmGCi7xz6zOC3xWORJZSNOyZeJ
        YzSKFmoMZkcFMfslTW1jp9fwe1xl3HWjRTBDMA4GA1UdDwEB/wQEAwIBBjASBgNV
        HRMBAf8ECDAGAQH/AgEBMB0GA1UdDgQWBBTch60qxQvLl+AfDfcaXmjvT8GvpzAK
        BggqhkjOPQQDAgNIADBFAiBqraIP0l2U0oNuH0+rf36hDks94wSB5EGlGH3lYNMR
        ugIhANkbukX5hOP8pJDRWP/pYuv6MBnRY4BS8gpp9Vu31qOb
        -----END CERTIFICATE-----
    """.trimIndent()

    @Test
    fun `the verification of a certificate uses the timestamp of the query`() {
        fun verified(timestamp: Instant, query: String) =
            ((rego(timestamp).eval(query, input = Obj.of("cert" to Str(root))) as Arr)[0])
        // As in OPA, the builtins need at least two certificates. The root is also the leaf.
        val plain = "crypto.x509.parse_and_verify_certificates(concat(\"\\n\", [input.cert, input.cert]))"
        val withOptions = "crypto.x509.parse_and_verify_certificates_with_options(concat(\"\\n\", [input.cert, input.cert]), {})"
        assertEquals(Bool.TRUE, verified(Instant.parse("2026-01-01T00:00:00Z"), plain))
        assertEquals(Bool.FALSE, verified(Instant.parse("2032-01-01T00:00:00Z"), plain))
        assertEquals(Bool.TRUE, verified(Instant.parse("2026-01-01T00:00:00Z"), withOptions))
        assertEquals(Bool.FALSE, verified(Instant.parse("2032-01-01T00:00:00Z"), withOptions))
    }
}

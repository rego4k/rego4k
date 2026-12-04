package rego4k.http4k

import org.http4k.format.Gson
import org.http4k.format.Jackson
import org.http4k.format.Json
import org.http4k.format.KondorJson
import org.http4k.format.Moshi
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtins
import rego4k.stdlib.stdlib
import rego4k.values.Arr
import rego4k.values.Num
import java.math.BigDecimal
import rego4k.re2.Re2Engine

class JsonNodesTest {
    private val policy = Rego(Builtins.stdlib.pure(Re2Engine)).compile(
        mapOf(RegoFileName("example.rego") to RegoFile("package example\nallow if input.user in data.admins\nnumbers := [1, 2.5, 12345678901234567890]"))
    )

    private fun <NODE> roundTrip(json: Json<NODE>) {
        val input = json.parseValue("""{"user": "alice"}""")
        val data = json.toValue(json.parse("""{"admins": ["alice"]}"""))
        val result = policy.eval("data.example", input, data)!!
        // as text, because the formats make different node types for the same number
        val expected = json.parse("""{"allow": true, "numbers": [1, 2.5, 12345678901234567890]}""")
        with(json) { assertEquals(expected.asCompactJsonString(), fromValue(result).asCompactJsonString()) }
    }

    /** The format reads an integer and a decimal, and an integer larger than a `Long` as [large]. */
    private fun <NODE> numbers(json: Json<NODE>, large: String = "12345678901234567890") {
        val expected = Arr(listOf(Num(BigDecimal(1)), Num(BigDecimal("2.5")), Num(BigDecimal(large))))
        assertEquals(expected, json.parseValue("[1, 2.5, 12345678901234567890]"))
    }

    @Test fun `Jackson reads numbers`() = numbers(Jackson)
    @Test fun `Gson reads numbers`() = numbers(Gson)
    @Test fun `Kondor reads numbers`() = numbers(KondorJson())

    // Moshi's parser reads an integer larger than a Long as a Double, so the node has lost the last digits.
    @Test fun `Moshi reads numbers, and a large integer as a Double`() = numbers(Moshi, large = "12345678901234567000")

    @Test fun jackson() = roundTrip(Jackson)
    @Test fun gson() = roundTrip(Gson)
    @Test fun moshi() = roundTrip(Moshi)
    @Test fun kondor() = roundTrip(KondorJson())

    @Test
    fun `sets become arrays and keys that are not strings become JSON text`() {
        val out = Rego(Builtins.stdlib.pure(Re2Engine)).compile(mapOf(RegoFileName("p.rego") to RegoFile("package p\ns := {3, 1, 2}\no := {1: \"a\"}")))
            .eval("[data.p.s, data.p.o]")!!
        assertEquals(Jackson.parse("""[[1, 2, 3], {"1": "a"}]"""), Jackson.fromValue(out))
    }

    @Test
    fun `an unpaired surrogate becomes U+FFFD, as in Go`() {
        assertEquals(rego4k.values.Str("a�b"), Jackson.toValue(Jackson.string("a\uD800b")))
    }
}

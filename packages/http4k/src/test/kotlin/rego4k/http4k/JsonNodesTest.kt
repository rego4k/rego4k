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

class JsonNodesTest {
    private val policy = Rego(Builtins.stdlib).compile(
        mapOf(RegoFileName("example.rego") to RegoFile("package example\nallow if input.user in data.admins\nnumbers := [1, 2.5, 12345678901234567890]"))
    )

    private fun <NODE> roundTrip(json: Json<NODE>) {
        val input = json.toValue(json.parse("""{"user": "alice"}"""))
        val data = json.toValue(json.parse("""{"admins": ["alice"]}"""))
        val result = policy.eval("data.example", input, data)!!
        // as text, because the formats make different node types for the same number
        val expected = json.parse("""{"allow": true, "numbers": [1, 2.5, 12345678901234567890]}""")
        with(json) { assertEquals(expected.asCompactJsonString(), fromValue(result).asCompactJsonString()) }
    }

    @Test fun jackson() = roundTrip(Jackson)
    @Test fun gson() = roundTrip(Gson)
    @Test fun moshi() = roundTrip(Moshi)
    @Test fun kondor() = roundTrip(KondorJson())

    @Test
    fun `sets become arrays and keys that are not strings become JSON text`() {
        val out = Rego(Builtins.stdlib).compile(mapOf(RegoFileName("p.rego") to RegoFile("package p\ns := {3, 1, 2}\no := {1: \"a\"}")))
            .eval("[data.p.s, data.p.o]")!!
        assertEquals(Jackson.parse("""[[1, 2, 3], {"1": "a"}]"""), Jackson.fromValue(out))
    }

    @Test
    fun `an unpaired surrogate becomes U+FFFD, as in Go`() {
        assertEquals(rego4k.values.Str("a�b"), Jackson.toValue(Jackson.string("a\uD800b")))
    }
}

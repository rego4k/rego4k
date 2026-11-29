package rego4k

import rego4k.builtins.StandardBuiltins
import org.http4k.format.Gson
import org.http4k.format.Jackson
import org.http4k.format.Json
import org.http4k.format.Moshi
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class RegoApiTest {
    private val policy = """
        package example

        default allow := false

        allow if {
            input.user in data.admins
        }

        greeting := hello(input.user)
    """.trimIndent()

    private fun <NODE> roundTrip(json: Json<NODE>) {
        val rego = Rego(json) { builtins(StandardBuiltins.all); builtin("hello", 1) { args -> Str("hello ${args.str(0)}") } }
        val compiled = rego.compile(mapOf("example.rego" to policy))
        val data = json.parse("""{"admins": ["alice"]}""")

        val alice = compiled.query("x = data.example", input = json.parse("""{"user": "alice"}"""), data = data)
        assertEquals(1, alice.size)
        assertEquals(json.parse("""{"allow": true, "greeting": "hello alice"}"""), alice[0]["x"])

        val bob = compiled.eval("data.example.allow", input = json.parse("""{"user": "bob"}"""), data = data)
        assertEquals(json.boolean(false), bob)

        assertNull(compiled.eval("data.example.missing"))
    }

    @Test fun jackson() = roundTrip(Jackson)
    @Test fun gson() = roundTrip(Gson)
    @Test fun moshi() = roundTrip(Moshi)

    @Test
    fun `sets and non-string keys come out as JSON`() {
        val out = Rego(Jackson) { builtins(StandardBuiltins.all) }.compile(mapOf("p.rego" to "package p\ns := {3, 1, 2}\no := {1: \"a\"}"))
            .eval("[data.p.s, data.p.o]")
        assertEquals(Jackson.parse("""[[1, 2, 3], {"1": "a"}]"""), out)
    }

    @Test
    fun `the engine has only the builtins that you register`() {
        val rego = Rego(Jackson) { builtin("pick", 3) { args -> if (args.bool(0)) args[1] else args[2] } }
        val policy = rego.compile(mapOf("p.rego" to "package p\nx := pick(true, \"yes\", \"no\")"))
        assertEquals(Jackson.parse("\"yes\""), policy.eval("data.p.x"))

        // Operators are builtins too: without the standard library, `==` is an undefined function.
        val e = assertThrows<RegoException> { rego.compile(mapOf("q.rego" to "package q\ny := 1 == 1")) }
        assertEquals("q.rego:2: rego_type_error: undefined function equal", e.fullMessage)
    }
}

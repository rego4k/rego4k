package rego4k.server.api

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.builtins.Builtins
import rego4k.errors.RegoException
import rego4k.parser.grammar.Parser

/** The contract of the Query API compares the errors with OPA. These queries show that the check finds each use at any depth. */
class UnsafeBuiltinsTest {
    private fun check(query: String, unsafe: UnsafeBuiltins = UnsafeBuiltins()) = unsafe.check(Parser(Builtins.NONE).parseQuery(query))

    private val uses = listOf(
        "http.send({})",
        "x := {1: [http.send({})]}",
        "not http.send({})",
        "every x in [1] { http.send({\"x\": x}) }",
        "x := [y | y := is_object({}) with is_object as http.send]",
        "x := [y | y := {z | z := data.p.f({}) with data.p.f as http[\"send\"]}]",
        "every x in [1] { is_object({\"x\": x}) with is_object as http.send }",
        "x := $\"{is_object({}) with is_object as http.send}\"",
        "x := data.p.r with input as http.send({})",
    )

    @Test
    fun `a use of http_send at any depth is an error`() {
        for (query in uses) assertThrows<RegoException>(query) { check(query) }
    }

    @Test
    fun `a call of a policy that can call http_send is not an error`() {
        assertEquals(Unit, check("x := data.p.status with input.url as \"http.send\""))
    }

    @Test
    fun `DANGEROUSLY_ALLOW_ALL accepts each use of http_send`() {
        for (query in uses) assertEquals(Unit, check(query, UnsafeBuiltins.DANGEROUSLY_ALLOW_ALL), query)
    }

    @Test
    fun `a custom set restricts the named builtins`() {
        assertThrows<RegoException> { check("net.lookup_ip_addr(\"example.com\")", UnsafeBuiltins(setOf("net.lookup_ip_addr"))) }
        assertEquals(Unit, check("http.send({})", UnsafeBuiltins(setOf("net.lookup_ip_addr"))))
    }
}

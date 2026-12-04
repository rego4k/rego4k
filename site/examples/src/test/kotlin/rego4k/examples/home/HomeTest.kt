package rego4k.examples.home

import org.http4k.core.Filter
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.core.Status.Companion.UNAUTHORIZED
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtins
import rego4k.compile
import rego4k.impure.impure
import rego4k.parser.grammar.Parser
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import rego4k.values.Bool
import rego4k.re2.Re2Engine

/** The programs of the home page (`site/content/src/main/kotlin/rego4k/site/home/HomePage.kt`). */
class HomeTest {
    @Test
    fun `the parser gives the expression as Kotlin data`() {
        // An expression has its location in its equality.
        assertEquals(someInExpr, Parser().parseQuery(someInQuery).single().copy(location = null))
    }

    @Test
    fun `the shaken bundle keeps only the rules that the entrypoint reaches, as the page shows them`() {
        val shaken = deploy()
        // The page shows the files of shakenHomeBundle. The shake keeps a comment, so the lines of the example markers do not count.
        fun code(text: String) = text.lines().filterNot { it.startsWith("# example") }.joinToString("\n").trim()
        for (file in listOf("authz/policy.rego", "lib/roles.rego")) {
            assertEquals(code(shakenHomeBundle.resolve(file).toFile().readText()), code(shaken.bundle.modules.getValue(RegoFileName(file)).source), file)
        }
        assertEquals(setOf("internal.member_2"), shaken.builtins)
    }

    @Test
    fun `a pure engine rejects an impure builtin`() {
        assertEquals(Bool.TRUE, auditedRego().evalTerm("time.now_ns() > 0"))
        assertThrows<IllegalArgumentException> { Rego(Builtins.stdlib.pure(Re2Engine) + Builtins.stdlib.provided + Builtins.stdlib.impure, pure = true) }
    }

    @Test
    fun `the decorator of the parser is a part of the engine`() {
        val log = mutableListOf<String>()
        val policy = timedRego(log::add).compile(RegoFileName("p.rego") to RegoFile("package p\n\nallow := true\n"))
        assertEquals(Bool.TRUE, policy.eval("data.p.allow"))
        assertEquals(listOf("parse"), log.map { it.substringBefore(':') })
    }

    @Test
    fun `the application mounts OPA's API and the debugger below its own paths`() {
        val adminLogin = Filter { next -> { request -> if (request.header("Authorization") == null) Response(UNAUTHORIZED) else next(request) } }
        val application = adminApplication(adminLogin) { Response(OK).body("admin") }
        fun admin(request: Request) = application(request.header("Authorization", "Bearer admin"))
        assertEquals(UNAUTHORIZED, application(Request(GET, "/admin")).status)
        assertEquals("admin", admin(Request(GET, "/admin")).bodyString())
        val decision = admin(Request(POST, "/admin/policies/opa/v1/data/authz/allow").body("""{"input": {"user": "alice"}}"""))
        assertEquals("""{"result":true}""", decision.bodyString().replace(Regex("\\s"), ""))
        assertTrue(admin(Request(GET, "/admin/policies/debug/?bundle=authz")).bodyString().contains("Admin: policies"))
    }

    @Test
    fun `the application gets the decision for the JSON of a request`() {
        assertTrue(allowed("package authz\n\nallow if input.user == \"alice\"\n", """{"user": "alice"}"""))
        assertFalse(allowed("package authz\n\nallow if input.user == \"alice\"\n", """{"user": "bob"}"""))
    }
}

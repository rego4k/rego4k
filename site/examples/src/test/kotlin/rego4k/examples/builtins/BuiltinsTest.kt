package rego4k.examples.builtins

import org.http4k.core.Method.GET
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.routing.bind
import org.http4k.routing.routes
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtin
import rego4k.builtins.Builtins
import rego4k.builtins.bool
import rego4k.builtins.str
import rego4k.bundles.Bundle
import rego4k.errors.RegoException
import rego4k.evaluator.QueryResult
import rego4k.httpsend.httpSend
import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import rego4k.values.Arr
import rego4k.values.Bool
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.Str
import java.nio.file.Path
import java.time.Instant
import java.time.InstantSource
import kotlin.io.path.readText
import rego4k.re2.Re2Engine

/** The programs of the page "Builtins: pure, provided and impure" (`site/content/pages/builtins.md`). */
class BuiltinsTest {
    @Test
    fun `an engine gets its builtins as a value`() {
        builtinSets()
        // The last two engines of the example: a builtin of your own, and only your own builtins.
        val hello = Rego(Builtins.stdlib.pure(Re2Engine) + Builtin.Pure("hello", 1) { args -> Str("hello ${args.str(0)}") })
        val pick = Rego(Builtins.of(Builtin.Pure("pick", 3) { args -> if (args.bool(0)) args[1] else args[2] }))
        assertEquals(Str("hello bob"), hello.evalTerm("hello(\"bob\")"))
        assertEquals(Num(2), pick.evalTerm("pick(false, 1, 2)"))
        assertThrows<RegoException> { pick.evalTerm("count([1])") }
    }

    @Test
    fun `an engine gets only the builtins of a shaken bundle`() {
        val bundle = Bundle.of(listOf("authz/policy.rego" to "package authz\n\nallow if count(input.roles) > 0\n".toByteArray()))
        val (names, rego) = onlyBuiltins(bundle)
        assertEquals(setOf("count", "gt"), names)
        assertTrue(bundle.compile(rego).allowed("data.authz.allow", Obj.of("roles" to Arr(listOf(Str("admin"))))))
    }

    @Test
    fun `the dependencies show the kinds of the builtins`() {
        builtinKinds()
        val error = assertThrows<RegoException> { Rego(Builtins.stdlib.pure(Re2Engine)).compileModules(emptyList()).prepare("x := time.now_ns()").result(strictBuiltinErrors = true) }
        assertTrue("add Builtins.stdlib.provided" in error.message, error.message)
        assertEquals(Bool.TRUE, Rego(Builtins.stdlib.pure(Re2Engine) + Builtins.stdlib.provided).evalTerm("time.now_ns() > 0"))
        assertEquals(Bool.TRUE, Rego(Builtins.stdlib.pure(Re2Engine) + Builtins.stdlib.provided + Builtins.stdlib.impure).evalTerm("rand.intn(\"x\", 10) < 10"))
        assertThrows<IllegalArgumentException> { Rego(Builtins.stdlib.pure(Re2Engine) + Builtins.stdlib.impure, pure = true) }
    }

    /** The rules of `kinds.rego` and `questions.rego` read the time, the time zone data or a value that changes. */
    private val rotaRego = Rego(
        Builtins.stdlib.pure(Re2Engine) + Builtins.stdlib.provided + Builtins.stdlib.impure +
            Builtins.httpSend(routes("/today" bind GET to { Response(OK).header("Content-Type", "application/json").body("""{"on_call": true}""") })),
        clock = InstantSource.fixed(Instant.parse("2026-01-15T09:00:00Z")),
    )
    private val token = Obj.of("token" to Obj.of("exp" to Num(Instant.parse("2026-02-01T00:00:00Z").epochSecond)))

    private fun result(file: String, query: String): QueryResult {
        val source = Path.of("src/main/kotlin/rego4k/examples/builtins/$file").readText()
        return rotaRego.compile(mapOf(RegoFileName(file) to RegoFile(source))).prepare(query).result(token)
    }

    @Test
    fun `each rule of the kinds reads what its comment states`() {
        val expired = result("kinds.rego", "data.kinds.expired")
        assertEquals(Instant.parse("2026-01-15T09:00:00Z"), expired.provided.time)
        assertNull(expired.provided.zoneData)
        assertFalse(expired.calledImpureBuiltin)
        assertNotNull(result("kinds.rego", "data.kinds.late").provided.zoneData)
        assertTrue(result("kinds.rego", "data.kinds.ticket").calledImpureBuiltin)
    }

    @Test
    fun `each rule of the same question reads a value that is not in the input`() {
        val tokenValid = result("questions.rego", "data.questions.token_valid")
        assertEquals(listOf(listOf(Bool.TRUE)), tokenValid.expressions)
        assertEquals(Instant.parse("2026-01-15T09:00:00Z"), tokenValid.provided.time)
        val onCall = result("questions.rego", "data.questions.on_call")
        assertEquals(listOf(listOf(Bool.TRUE)), onCall.expressions)
        assertTrue(onCall.calledImpureBuiltin)
        assertNotNull(result("questions.rego", "data.questions.working_hours").provided.zoneData)
    }

    @Test
    fun `a test fixes each provided value`() {
        val (provided, impure) = fixedProviders()
        assertEquals(Instant.parse("2026-01-15T09:00:00Z"), provided.time)
        assertTrue(provided.zoneData!!.matches(Regex("\\d{4}[a-z]")))
        assertFalse(impure)
    }

    @Test
    fun `a query gives the same solutions at the recorded time`() {
        val (provided, impure, same) = reproducedResult(token)
        assertEquals(Instant.parse("2026-01-15T09:00:00Z"), provided.time)
        assertNull(provided.zoneData)
        assertFalse(impure)
        assertTrue(same)
        // On another day, with the clock of the system, the recorded time gives the same solutions.
        val later = Rego(Builtins.stdlib.pure(Re2Engine) + Builtins.stdlib.provided).compile(providedModules()).prepare("data.authz.token_valid")
        assertEquals(listOf(listOf(Bool.TRUE)), later.result(token, timestamp = Instant.parse("2026-01-15T09:00:00Z")).expressions)
    }

    @Test
    fun `a parser can read the metadata blocks as comments`() {
        val source = "package p\n\n# METADATA\n# title: Allow\nallow := rego.metadata.rule()\n"
        assertEquals(Obj.EMPTY, metadataAsComments().compile(mapOf(RegoFileName("p.rego") to RegoFile(source))).eval("data.p.allow"))
    }

    @Test
    fun `http send calls a handler in a test and a client in production`() {
        httpSendEngines("a token")
        val test = Rego(Builtins.stdlib.pure(Re2Engine) + Builtins.httpSend(routes("/users/{id}" bind GET to { Response(OK).body("{}") })))
        assertEquals(Str("{}"), test.evalTerm("http.send({\"method\": \"GET\", \"url\": \"https://users/users/alice\"}).raw_body"))
    }
}

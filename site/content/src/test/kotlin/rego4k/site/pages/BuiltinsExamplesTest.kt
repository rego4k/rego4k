package rego4k.site.pages

import org.http4k.client.JavaHttpClient
import org.http4k.core.Method.GET
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.core.then
import org.http4k.filter.ClientFilters
import org.http4k.routing.bind
import org.http4k.routing.routes
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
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
import rego4k.engines.standard
import rego4k.bundles.shaking.shake
import rego4k.errors.RegoException
import rego4k.httpsend.httpSend
import rego4k.impure.impure
import rego4k.parser.grammar.MetadataBlocks
import rego4k.parser.grammar.Parser
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import rego4k.values.Bool
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.yaml.yaml
import java.time.Instant
import java.time.InstantSource
import java.time.ZoneId

/** The examples of the page "Builtins: pure, provided and impure" (`pages/builtins.md`). */
class BuiltinsExamplesTest {
    @Test
    fun `an engine gets its builtins as a value`() {
        // example builtins-sets
        Rego.standard()                                                          // the pure builtins of OPA's library: Builtins.stdlib
        Rego(Builtins.stdlib + Builtins.provided)                                // and the provided builtins (rego4k-builtins-stdlib-provided)
        Rego(Builtins.stdlib + Builtins.provided + Builtins.impure)              // and the impure builtins (rego4k-builtins-stdlib-impure)
        Rego(Builtins.stdlib + Builtin.Pure("hello", 1) { args -> Str("hello ${args.str(0)}") })   // and one of your own
        Rego(Builtins.of(Builtin.Pure("pick", 3) { args -> if (args.bool(0)) args[1] else args[2] }))   // only your own
        // example end
        // The example makes each engine. These two are the same as the last two engines of the example.
        val hello = Rego(Builtins.stdlib + Builtin.Pure("hello", 1) { args -> Str("hello ${args.str(0)}") })
        val pick = Rego(Builtins.of(Builtin.Pure("pick", 3) { args -> if (args.bool(0)) args[1] else args[2] }))
        assertEquals(Str("hello bob"), hello.evalTerm("hello(\"bob\")"))
        assertEquals(Num(2), pick.evalTerm("pick(false, 1, 2)"))
        assertThrows<RegoException> { pick.evalTerm("count([1])") }
    }

    @Test
    fun `an engine gets only the builtins of a shaken bundle`() {
        val bundle = Bundle.of(listOf("authz/policy.rego" to "package authz\n\nallow if count(input.roles) > 0\n".toByteArray()))
        // example builtins-only
        val shaken = bundle.shake(Rego(Builtins.stdlib + Builtins.yaml), "authz/allow")
        val rego = Rego((Builtins.stdlib + Builtins.yaml).only(shaken.builtins))
        // example end
        assertEquals(setOf("count", "gt"), shaken.builtins)
        assertTrue(bundle.compile(rego).allowed("data.authz.allow", Obj.of("roles" to rego4k.values.Arr(listOf(Str("admin"))))))
    }

    @Test
    fun `the dependencies show the kinds of the builtins`() {
        // example builtins-kinds
        Rego.standard()                                               // time.now_ns() fails: add Builtins.provided
        Rego(Builtins.stdlib + Builtins.provided)                     // the results can be reproduced
        Rego(Builtins.stdlib + Builtins.provided + Builtins.impure)   // OPA's library, without the yaml.* builtins
        Rego(Builtins.stdlib + Builtins.provided, pure = true)        // rejects each impure builtin when the builtins are registered
        // example end
        val error = assertThrows<RegoException> { Rego(Builtins.stdlib).compileModules(emptyList()).prepare("x := time.now_ns()").result(strictBuiltinErrors = true) }
        assertTrue("add Builtins.provided" in error.message, error.message)
        assertEquals(Bool.TRUE, Rego(Builtins.stdlib + Builtins.provided).evalTerm("time.now_ns() > 0"))
        assertEquals(Bool.TRUE, Rego(Builtins.stdlib + Builtins.provided + Builtins.impure).evalTerm("rand.intn(\"x\", 10) < 10"))
        assertThrows<IllegalArgumentException> { Rego(Builtins.stdlib + Builtins.impure, pure = true) }
    }

    private val modules = mapOf(
        RegoFileName("authz.rego") to RegoFile(
            """
            package authz

            late if time.clock([time.now_ns(), "America/Mexico_City"])[0] >= 18

            token_valid if time.now_ns() < input.token.exp * 1000000000
            """.trimIndent(),
        ),
    )

    @Test
    fun `a test fixes each provided value`() {
        val input = Obj.EMPTY
        // example builtins-providers
        val rego = Rego(
            Builtins.stdlib + Builtins.provided,
            clock = InstantSource.fixed(Instant.parse("2026-01-15T09:00:00Z")),   // the time of each query
            localZone = ZoneId.of("Europe/London"),                                 // the zone of "Local"
            runtime = Obj.of("env" to Obj.EMPTY),                                   // the value of opa.runtime
        )
        val result = rego.compile(modules).prepare("data.authz.late").result(input)
        val provided = result.provided              // the time 2026-01-15T09:00:00Z, and the version of the zone data, for example 2026e
        val impure = result.calledImpureBuiltin     // false
        // example end
        assertEquals(Instant.parse("2026-01-15T09:00:00Z"), provided.time)
        assertTrue(provided.zoneData!!.matches(Regex("\\d{4}[a-z]")))
        assertFalse(impure)
    }

    @Test
    fun `a query gives the same solutions at the recorded time`() {
        val policy = Rego(Builtins.stdlib + Builtins.provided, clock = InstantSource.fixed(Instant.parse("2026-01-15T09:00:00Z"))).compile(modules)
        val input = Obj.of("token" to Obj.of("exp" to Num(Instant.parse("2026-02-01T00:00:00Z").epochSecond)))
        val data = Obj.EMPTY
        // example reproduced-result
        val result = policy.prepare("data.authz.token_valid").result(input, data)
        val provided = result.provided              // the time 2026-01-15T09:00:00Z
        val impure = result.calledImpureBuiltin     // false
        val again = policy.prepare("data.authz.token_valid").result(input, data, timestamp = Instant.parse("2026-01-15T09:00:00Z"))
        // the same solutions, on any day
        // example end
        assertEquals(Instant.parse("2026-01-15T09:00:00Z"), provided.time)
        assertNull(provided.zoneData)
        assertFalse(impure)
        assertEquals(result.solutions, again.solutions)
        val later = Rego(Builtins.stdlib + Builtins.provided).compile(modules).prepare("data.authz.token_valid")
        assertEquals(result.solutions, later.result(input, data, timestamp = Instant.parse("2026-01-15T09:00:00Z")).solutions)
    }

    @Test
    fun `a parser can read the metadata blocks as comments`() {
        // example metadata-comments
        val rego = Rego(Builtins.stdlib, parser = Parser(metadataBlocks = MetadataBlocks.COMMENTS))
        // example end
        val source = "package p\n\n# METADATA\n# title: Allow\nallow := rego.metadata.rule()\n"
        assertEquals(Obj.EMPTY, rego.compile(mapOf(RegoFileName("p.rego") to RegoFile(source))).eval("data.p.allow"))
    }

    @Test
    fun `http send runs on a handler in a test and on a client in production`() {
        val token = "a token"
        // example http-send-handlers
        Rego(Builtins.stdlib + Builtins.httpSend(routes("/users/{id}" bind GET to { Response(OK).body("{}") })))   // a test, in memory
        Rego(Builtins.stdlib + Builtins.httpSend(ClientFilters.BearerAuth(token).then(JavaHttpClient())))         // production
        // example end
        val test = Rego(Builtins.stdlib + Builtins.httpSend(routes("/users/{id}" bind GET to { Response(OK).body("{}") })))
        assertEquals(Str("{}"), test.evalTerm("http.send({\"method\": \"GET\", \"url\": \"https://users/users/alice\"}).raw_body"))
    }
}

package rego4k.site.home

import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.head
import kotlinx.html.main
import kotlinx.html.nav
import kotlinx.html.title
import org.http4k.core.Filter
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.NoOp
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.core.Status.Companion.UNAUTHORIZED
import org.http4k.core.then
import org.http4k.format.Jackson
import org.http4k.routing.bind
import org.http4k.routing.routes
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.compile
import rego4k.ast.Expr
import rego4k.ast.exprkinds.SomeIn
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Var
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.bundles.shaking.shake
import rego4k.caches.RegoCache
import rego4k.engines.standard
import rego4k.debugger.catalogs.BundleCatalog
import rego4k.debugger.catalogs.CatalogBundle
import rego4k.debugger.components.PageFrame
import rego4k.debugger.server.Debugger
import rego4k.debugger.signals.SourceFile
import rego4k.http4k.parseValue
import rego4k.impure.impure
import rego4k.parser.grammar.Parser
import rego4k.provided.provided
import rego4k.server.DecisionServer
import rego4k.server.bundles.HostedBundles
import rego4k.server.mounts.Mount
import rego4k.server.opa.OpaApi
import rego4k.site.Artifacts
import rego4k.stdlib.stdlib
import rego4k.values.Bool
import rego4k.values.Str

/** The examples of the home page. Each test runs one example. */
class HomeExamplesTest {
    private val roles = """
        # example home-lib-roles
        package lib.roles

        is_admin(user) if user in data.roles.admins     # kept: authz.allow calls it
        can_audit(user) if user in data.roles.auditors  # removed: not reachable
        # example end
    """.trimIndent()

    private val authzPolicy = "package authz\n\nimport data.lib.roles\n\nallow if roles.is_admin(input.user)\n"

    private val bundle = Bundle.of(
        listOf(
            "lib/roles.rego" to roles.toByteArray(),
            "authz/policy.rego" to authzPolicy.toByteArray(),
            "roles/data.json" to """{"admins": ["alice"], "auditors": ["bob"]}""".toByteArray(),
        ),
    )

    @Test
    fun `the parser gives the expression as Kotlin data`() {
        val query = """
            # example home-some-in
            some role in input.user.roles
            # example end
        """
        val expected =
            // example home-ast
            Expr(
                SomeIn(
                    key = null,
                    value = Var("role"),
                    collection = Ref(
                        head = Var("input"),
                        path = listOf(Scalar(Str("user")), Scalar(Str("roles"))),
                    ),
                ),
            )
            // example end
        assertEquals(expected, Parser().parseQuery(query).single().copy(location = null))   // an expression has its location in its equality
    }

    @Test
    fun `the shaken bundle keeps only the rules that the entrypoint reaches`() {
        val rego = Rego(Builtins.stdlib)
        // example shake
        val shaken = bundle.shake(rego, "authz/allow")
        // example end
        val shakenRoles = shaken.bundle.modules.getValue(RegoFileName("lib/roles.rego")).source
        assertTrue("is_admin" in shakenRoles)
        assertFalse("can_audit" in shakenRoles)
        assertEquals(setOf("internal.member_2"), shaken.builtins)
    }

    @Test
    fun `a pure Rego rejects an impure builtin`() {
        val rego =
            // example home-pure
            // rejects each impure builtin when the builtins are registered
            Rego(Builtins.stdlib + Builtins.provided, pure = true)
            // example end
        assertEquals(Bool.TRUE, rego.evalTerm("time.now_ns() > 0"))
        assertThrows<IllegalArgumentException> { Rego(Builtins.stdlib + Builtins.provided + Builtins.impure, pure = true) }
    }

    private val timed = mutableListOf<String>()

    private fun <T> logTime(name: String, block: () -> T): T = block().also { timed += name }

    @Test
    fun `a decorator of the parser is a part of the engine`() {
        // example replaceable-parts
        val parser = Parser(Builtins.stdlib)
        val rego = Rego(
            builtins = Builtins.stdlib,
            parser = object : Parser by parser {   // a decorator of the default parser
                override fun parseModule(source: String, file: String) =
                    logTime("parse") { parser.parseModule(source, file) }
            },
            cache = RegoCache(maxBytes = 64_000_000),
        )
        // example end
        assertEquals(Bool.TRUE, rego.compile(mapOf(RegoFileName("p.rego") to RegoFile("package p\n\nallow := true\n"))).eval("data.p.allow"))
        assertEquals(listOf("parse"), timed)
    }

    @Test
    fun `a host application mounts OPA's API and the debugger below its own paths`() {
        val rego = Rego(Builtins.stdlib, cache = RegoCache())
        val bundles = HostedBundles(rego, { bundle })
        val myCatalog = object : BundleCatalog {
            override fun bundles() = listOf(CatalogBundle("authz", null, "6c1f"))
            override fun files(name: String) = if (name == "authz") listOf(SourceFile("authz/policy.rego", authzPolicy)) else null
        }
        val adminFrame = PageFrame { debugger ->
            head { title("Admin: policies"); debugger.head(this) }
            body {
                nav { a("/admin") { +"Admin" } }
                main { debugger.content(this) }
            }
        }
        val adminLogin = Filter { next -> { request -> if (request.header("Authorization") == null) Response(UNAUTHORIZED) else next(request) } }
        val adminHome = { _: Request -> Response(OK).body("admin") }
        // example home-http4k
        val opa = DecisionServer(Filter.NoOp, listOf(OpaApi.module(bundles)))
        val debugger = Debugger(rego, catalog = myCatalog, frame = adminFrame)   // your navigation around it
        val application = adminLogin.then(
            routes(
                "/admin" bind GET to adminHome,
                Mount("/admin/policies/opa", opa).route,
                Mount("/admin/policies/debug", debugger).route,
            ),
        )
        // example end
        fun admin(request: Request) = application(request.header("Authorization", "Bearer admin"))
        assertEquals(UNAUTHORIZED, application(Request(GET, "/admin")).status)
        assertEquals("admin", admin(Request(GET, "/admin")).bodyString())
        val decision = admin(Request(POST, "/admin/policies/opa/v1/data/authz/allow").body("""{"input": {"user": "alice"}}"""))
        assertEquals("""{"result":true}""", decision.bodyString().replace(Regex("\\s"), ""))
        assertTrue(admin(Request(GET, "/admin/policies/debug/?bundle=authz")).bodyString().contains("Admin: policies"))
    }

    @Test
    fun `the build file names modules of the repository`() {
        val buildFile = $$"""
            // example home-build-file
            dependencies {
                implementation(platform("dev.rego4k:rego4k-bom:$rego4kVersion"))
                implementation("dev.rego4k:rego4k-core")
                implementation("dev.rego4k:rego4k-builtins-stdlib-pure")
                testImplementation("dev.rego4k:rego4k-testing-junit")
            }
            // example end
        """
        assertEquals(emptyList<String>(), Artifacts.unknown(buildFile))
    }

    @Test
    fun `an application asks the policy with the JSON of a request`() {
        val source = "package authz\n\nallow if input.user == \"alice\"\n"
        val requestBody = """{"user": "alice"}"""
        // example home-authz
        val policy = Rego.standard().compile(RegoFileName("authz.rego") to RegoFile(source))

        val input = Jackson.parseValue(requestBody)                  // rego4k-http4k-json
        val allowed = policy.allowed("data.authz.allow", input)
        // example end
        assertTrue(allowed)
    }
}

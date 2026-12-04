package rego4k

import rego4k.builtins.*
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.builtins.Builtins
import rego4k.errors.RegoException
import rego4k.stdlib.stdlib
import rego4k.values.*
import rego4k.stdlib.regex.JavaRegexEngine

class RegoApiTest {
    private val policy = Rego(Builtins.Pure.stdlib(JavaRegexEngine) + Builtin.Pure("hello", 1) { args -> Str("hello ${args.str(0)}") }).compile(
        mapOf(
            RegoFileName("example.rego") to RegoFile(
                """
                package example

                default allow := false

                allow if {
                    input.user in data.admins
                }

                greeting := hello(input.user)
                """.trimIndent(),
            ),
        ),
    )
    private val data = Obj.of("admins" to Arr(listOf(Str("alice"))))

    @Test
    fun `query gives the bindings of each solution, and eval gives one value`() {
        val alice = policy.query("x = data.example", input = Obj.of("user" to Str("alice")), data = data)
        assertEquals(listOf(mapOf("x" to Obj.of("allow" to Bool.TRUE, "greeting" to Str("hello alice")))), alice)

        assertEquals(Bool.FALSE, policy.eval("data.example.allow", input = Obj.of("user" to Str("bob")), data = data))
        assertNull(policy.eval("data.example.missing"))
    }

    /** OPA gives one result for each solution, even if two solutions have the same bindings. The expected results come from OPA 1.23.0. */
    @Test
    fun `query gives one map for each solution, also for equal bindings`() {
        val rego = Rego(Builtins.Pure.stdlib(JavaRegexEngine)).compile(emptyMap())
        assertEquals(listOf(mapOf("y" to Null), mapOf("y" to Null)), rego.query("some y in [null, null]"))
        assertEquals(listOf(mapOf("x" to Num(1)), mapOf("x" to Num(1))), rego.query("x = input.c[_]", input = Obj.of("c" to Arr(listOf(Num(1), Num(1))))))
    }

    @Test
    fun `allowed is true only for exactly one solution whose single value is true`() {
        val rules = Rego(Builtins.Pure.stdlib(JavaRegexEngine)).compile(mapOf(RegoFileName("authz.rego") to RegoFile("""
            package authz
            allow if input.user == "admin"
            deny := false
            level := 1
            roles := ["a", "b"]
        """.trimIndent())))
        val admin = Obj.of("user" to Str("admin"))
        assertEquals(true, rules.allowed("data.authz.allow", admin))
        assertEquals(false, rules.allowed("data.authz.allow", Obj.of("user" to Str("bob"))), "undefined")
        assertEquals(false, rules.allowed("data.authz.deny"), "false")
        assertEquals(1, rules.query("data.authz.deny").size, "false has a solution, so the count of solutions is no decision")
        assertEquals(false, rules.allowed("data.authz.level"), "a value that is not true")
        assertEquals(false, rules.allowed("data.authz.roles[_]"), "more than one solution")
        assertEquals(false, rules.allowed("x := data.authz.allow", admin), "bindings")
        assertEquals(true, rules.prepare("data.authz.allow").allowed(admin))
    }

    @Test
    fun `a prepared query is compiled one time and evaluated many times`() {
        val allow = policy.prepare("x = data.example.allow")
        assertEquals(Bool.TRUE, allow.eval(Obj.of("user" to Str("alice")), data).single()["x"])
        assertEquals(Bool.FALSE, allow.eval(Obj.of("user" to Str("bob")), data).single()["x"])
    }

    @Test
    fun `the engine has only the builtins that you give it`() {
        val rego = Rego(Builtins.of(Builtin.Pure("pick", 3) { args -> if (args.bool(0)) args[1] else args[2] }))
        assertEquals(Str("yes"), rego.compile(mapOf(RegoFileName("p.rego") to RegoFile("package p\nx := pick(true, \"yes\", \"no\")"))).eval("data.p.x"))

        // Operators are builtins too: without the standard library, `==` is an undefined function.
        val e = assertThrows<RegoException> { rego.compile(mapOf(RegoFileName("q.rego") to RegoFile("package q\ny := 1 == 1"))) }
        assertEquals("q.rego:2: rego_type_error: undefined function equal", e.fullMessage)
    }

    @Test
    fun `an unexpected exception in a builtin stops the query with an internal error`() {
        val rego = Rego(Builtins.of(Builtin.Pure("crash", 0) { throw IllegalStateException("bug") }))
        for (strict in listOf(false, true)) {
            val e = assertThrows<RegoException> { rego.compile(emptyMap()).query("x := crash()", strictBuiltinErrors = strict) }
            assertEquals(RegoException.INTERNAL, e.code)
            assertEquals("crash: java.lang.IllegalStateException: bug", e.message)
        }
    }

    @Test
    fun `a type error has the message of OPA, and the types in its details`() {
        val e = assertThrows<RegoException> { policy.query("1 = \"a\"") }
        assertEquals("match error", e.message)
        assertEquals("\tleft  : number\n\tright : string", e.details)
        assertEquals("1:1: rego_type_error: match error\n\tleft  : number\n\tright : string", e.fullMessage)
    }

    @Test
    fun `an error in a query gives the row and the column, as in OPA`() {
        val e = assertThrows<RegoException> { policy.query("x := 1; z := y + x") }
        assertEquals("1:14: rego_unsafe_var_error: var y is unsafe", e.fullMessage)
    }

    @Test
    fun `an error of a call is at the start of the call, as in OPA`() {
        val source = "package p\nr := y if {\n  y := input.x\n    / 0\n}\ns := count(\n  input.x)\n"
        val p = Rego(Builtins.Pure.stdlib(JavaRegexEngine)).compile(mapOf(RegoFileName("p.rego") to RegoFile(source)))
        val input = Obj.of("x" to Num(3))
        val div = assertThrows<RegoException> { p.query("x := data.p.r", input = input, strictBuiltinErrors = true) }
        assertEquals("p.rego:3: eval_builtin_error: div: divide by zero", div.fullMessage)
        val count = assertThrows<RegoException> { p.query("x := data.p.s", input = input, strictBuiltinErrors = true) }
        assertEquals("p.rego:6", count.location.toString())
    }
}

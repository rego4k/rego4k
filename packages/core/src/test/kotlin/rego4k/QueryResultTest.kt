package rego4k

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.builtins.Builtin
import rego4k.builtins.BuiltinException
import rego4k.builtins.Builtins
import rego4k.builtins.num
import rego4k.types.Type
import rego4k.values.*
import java.time.Instant
import java.time.InstantSource

class QueryResultTest {
    private val start = Instant.parse("2026-12-01T10:00:00Z")
    private val rego = Rego(
        Builtins.of(
            Builtin.Pure("double", 1) { args -> Num(args.num(0).value * 2.toBigDecimal()) },
            Builtin.Pure("now", 0) { Num(timestamp.epochSecond) },
            Builtin.Impure("dice", Type.anyFunction(0)) { Num(4) },
            Builtin.Impure("broken", Type.anyFunction(0)) { throw BuiltinException("no value") },
        ),
        timestamps = InstantSource.fixed(start),
    )
    private val policy = rego.compile(
        mapOf(
            RegoFileName("p.rego") to RegoFile(
                """
                package p
                pure := double(2)
                impure := dice()
                unused := dice()
                """.trimIndent(),
            ),
        ),
    )

    private fun calledImpureBuiltin(query: String) = policy.prepare(query).result().calledImpureBuiltin

    @Test
    fun `a query that calls only pure builtins is pure`() {
        assertEquals(false, calledImpureBuiltin("x := double(1)"))
        assertEquals(false, calledImpureBuiltin("x := data.p.pure"))
    }

    @Test
    fun `a query that calls an impure builtin is impure, also through a rule`() {
        assertEquals(true, calledImpureBuiltin("x := dice()"))
        assertEquals(true, calledImpureBuiltin("x := data.p.impure"))
    }

    @Test
    fun `an impure builtin that gives no value makes the query impure`() {
        assertEquals(true, calledImpureBuiltin("x := broken()"))
    }

    @Test
    fun `an impure builtin that a with replaces is not called`() {
        assertEquals(false, calledImpureBuiltin("x := dice() with dice as 3"))
        assertEquals(true, calledImpureBuiltin("x := now() with now as dice"))
    }

    @Test
    fun `each query starts pure`() {
        val prepared = policy.prepare("x := data.p[input]")
        assertEquals(listOf(true, false), listOf(Str("impure"), Str("pure")).map { prepared.result(it).calledImpureBuiltin })
    }

    @Test
    fun `the result has the timestamp of the query, and a query can run again at the same timestamp`() {
        val prepared = policy.prepare("x := now()")
        assertEquals(start, prepared.result().timestamp)
        val earlier = Instant.parse("2020-01-01T00:00:00Z")
        val again = prepared.result(timestamp = earlier)
        assertEquals(earlier, again.timestamp)
        assertEquals(listOf(mapOf("x" to Num(earlier.epochSecond))), again.solutions)
    }
}

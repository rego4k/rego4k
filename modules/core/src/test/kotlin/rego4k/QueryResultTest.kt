package rego4k

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.builtins.Builtin
import rego4k.builtins.BuiltinException
import rego4k.builtins.Builtins
import rego4k.builtins.contexts.ProvidedValues
import rego4k.builtins.contexts.ZoneData
import rego4k.builtins.num
import rego4k.builtins.str
import rego4k.types.Type
import rego4k.values.*
import java.time.Instant
import java.time.InstantSource
import java.time.ZoneId

class QueryResultTest {
    private val start = Instant.parse("2026-12-01T10:00:00Z")
    private val rego = Rego(
        Builtins.of(
            Builtin.Pure("double", 1) { args -> Num(args.num(0).value * 2.toBigDecimal()) },
            Builtin.Provided("now", Type.anyFunction(0)) { Num(time.epochSecond) },
            Builtin.Provided("zone", Type.anyFunction(1)) { args -> Str(zoneData.zone(args.str(0)).id) },
            Builtin.Provided("local", Type.anyFunction(0)) { Str(localZone.id) },
            Builtin.Provided("runtime", Type.anyFunction(0)) { runtime },
            Builtin.Impure("dice", Type.anyFunction(0)) { Num(4) },
            Builtin.Impure("broken", Type.anyFunction(0)) { throw BuiltinException("no value") },
        ),
        clock = InstantSource.fixed(start),
        localZone = ZoneId.of("Europe/Paris"),
        runtime = Obj.of("version" to Str("test")),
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

    private fun values(query: String) = policy.prepare(query).result().expressions

    @Test
    fun `a query with one expression gives the value of the expression in each solution`() {
        assertEquals(listOf(listOf(Num(4))), values("data.p.pure"))
        assertEquals(listOf(listOf(Bool.FALSE)), values("false"))
        assertEquals(listOf(listOf(Num(1)), listOf(Num(2))), values("[1, false, 2][_]"))
        assertEquals(emptyList<List<Value>>(), values("data.p.nothing"))
    }

    @Test
    fun `an expression that captures no value has the value true`() {
        assertEquals(listOf(listOf(Bool.TRUE), listOf(Bool.TRUE)), values("x := [1, 2][_]"))
        assertEquals(listOf(listOf(Bool.TRUE)), values("not false"))
    }

    @Test
    fun `a query with more expressions gives the value of each expression`() {
        assertEquals(listOf(listOf(Bool.TRUE, Num(2), Bool.TRUE)), values("x := 1; double(x); y = x"))
        assertEquals(emptyList<List<Value>>(), values("x := 1; false"))
    }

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

    private fun provided(query: String) = policy.prepare(query).result().provided

    @Test
    fun `the result records each provided value that the query read`() {
        assertEquals(ProvidedValues(), provided("x := double(1)"))
        assertEquals(ProvidedValues(time = start), provided("x := now()"))
        assertEquals(ProvidedValues(zoneData = ZoneData.version), provided("x := zone(\"Asia/Tokyo\")"))
        assertEquals(ProvidedValues(zoneData = ZoneData.version, localZone = ZoneId.of("Europe/Paris")), provided("x := local()"))
        assertEquals(ProvidedValues(runtime = Obj.of("version" to Str("test"))), provided("x := runtime()"))
        assertEquals(ProvidedValues(time = start, runtime = Obj.of("version" to Str("test"))), provided("x := [now(), runtime()]"))
    }

    @Test
    fun `a provided builtin that a with replaces reads nothing`() {
        assertEquals(ProvidedValues(), provided("x := now() with now as 3"))
    }

    @Test
    fun `the provided values of a result give the same result again`() {
        val prepared = policy.prepare("x := [now(), zone(\"Asia/Tokyo\"), local(), runtime()]")
        val first = prepared.result()
        val provided = first.provided
        assertEquals(ZoneData.version, provided.zoneData)
        val again = prepared.result(timestamp = provided.time!!, localZone = provided.localZone!!, runtime = provided.runtime!!)
        assertEquals(first.solutions, again.solutions)
        assertEquals(provided, again.provided)
    }

    @Test
    fun `a query can run again with the provided values of a result`() {
        val prepared = policy.prepare("x := [now(), local(), runtime()]")
        val earlier = Instant.parse("2020-01-01T00:00:00Z")
        val again = prepared.result(timestamp = earlier, localZone = ZoneId.of("Asia/Tokyo"), runtime = Obj.EMPTY)
        assertEquals(ProvidedValues(earlier, ZoneData.version, ZoneId.of("Asia/Tokyo"), Obj.EMPTY), again.provided)
        assertEquals(listOf(mapOf("x" to Arr(listOf(Num(earlier.epochSecond), Str("Asia/Tokyo"), Obj.EMPTY)))), again.solutions)
    }

    @Test
    fun `the impure calls of a query can come from a record, with no call of the builtin`() {
        val prepared = policy.prepare("x := [dice(), dice()]")
        val record = ArrayList<List<Value>>()
        val live = prepared.result(impureCalls = { builtin, _, call -> call().also { record += it; assertEquals("dice", builtin.name) } })
        assertEquals(listOf(listOf(Num(4)), listOf(Num(4))), record)
        val replayed = listOf(listOf(Num(1)), listOf(Num(6))).iterator()
        val replay = prepared.result(impureCalls = { _, _, _ -> replayed.next() })
        assertEquals(listOf(mapOf("x" to Arr(listOf(Num(4), Num(4))))), live.solutions)
        assertEquals(listOf(mapOf("x" to Arr(listOf(Num(1), Num(6))))), replay.solutions)
        assertEquals(true, replay.calledImpureBuiltin)
    }
}

package rego4k.builtins.calls

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtin
import rego4k.builtins.BuiltinException
import rego4k.builtins.Builtins
import rego4k.errors.RegoException
import rego4k.types.Type
import rego4k.values.*

/** A record of the impure calls of a query gives their results again, with only the parts that its filters allow. */
class CallRecordTest {
    private var rolls = 0

    /** A die, and a lookup whose result has a secret, with a filter that keeps only the `role`. */
    private val dice = Builtin.Impure("dice", Type.anyFunction(1), record = CallFilter.keepArgs()) { Num(++rolls) }
    private val keepRole = object : CallFilter {
        override fun args(args: List<Value>) = args
        override fun result(result: Value, hide: Hiding) = hide.keep(result as Obj, setOf(Str("role")))
    }
    private val lookup = Builtin.Impure("lookup", Type.anyFunction(1), record = keepRole) { args ->
        if (args[0] == Str("nobody")) throw BuiltinException("no user")
        Value.of("role" to "admin", "token" to "secret")
    }
    private val hidden = Builtin.Impure("hidden", Type.anyFunction(0)) { Num(1) }

    private val rego = Rego(Builtins.of(dice, lookup, hidden))

    private fun query(rules: String) = rego.compile(mapOf(RegoFileName("p.rego") to RegoFile("package p\n$rules"))).prepare("data.p.r")

    @Test
    fun `a replay gives the recorded results, and never calls the builtin`() {
        val query = query("r := [dice(\"a\"), dice(\"a\"), lookup(\"alice\").role, object.keys(lookup(\"alice\"))]".replace("object.keys(lookup(\"alice\"))", "lookup(\"alice\")"))
        val recorder = CallRecorder()
        val live = query.result(impureCalls = recorder).expressions
        assertTrue(recorder.complete)
        assertEquals(Value.of(listOf(1, 2, "admin", Value.of("role" to "admin"))), live.single().single())
        assertEquals(listOf(emptyList<Value>(), emptyList(), listOf(Str("alice")), listOf(Str("alice"))), recorder.calls.map { it.args })
        val replay = CallReplay(recorder.calls)
        assertEquals(live, query.result(impureCalls = replay).expressions)
        replay.finish()
        assertEquals(2, rolls)
        assertFalse(recorder.calls.toString().contains("secret"))
    }

    @Test
    fun `a read by name of a removed key stops the query`() {
        val recorder = CallRecorder()
        val error = assertThrows(RegoException::class.java) { query("r if not lookup(\"alice\").token").result(impureCalls = recorder) }
        assertEquals(HiddenKeys.UNRECORDED, error.code)
        assertEquals(error, recorder.failure)
    }

    @Test
    fun `a call that no record may hold makes the record incomplete`() {
        val recorder = CallRecorder()
        query("r := hidden()").result(impureCalls = recorder)
        assertFalse(recorder.complete)
        val all = CallRecorder(mapOf("hidden" to CallFilter.keepArgs()))
        query("r := hidden()").result(impureCalls = all)
        assertTrue(all.complete)
    }

    @Test
    fun `a failed call is in the record without its message`() {
        val recorder = CallRecorder()
        val query = query("r := lookup(\"nobody\")")
        query.result(impureCalls = recorder)
        assertEquals(listOf(RecordedCall("lookup", listOf(Str("nobody")), Outcome.Failed(isTypeError = false))), recorder.calls)
        val error = assertThrows(RegoException::class.java) { query.result(strictBuiltinErrors = true, impureCalls = CallReplay(recorder.calls)) }
        assertTrue(error.message.contains("recorded")) { error.message }
    }

    @Test
    fun `a replay fails if a call is not in the record`() {
        val recorder = CallRecorder()
        query("r := lookup(\"alice\").role").result(impureCalls = recorder)
        val other = assertThrows(RegoException::class.java) { query("r := lookup(\"bob\").role").result(impureCalls = CallReplay(recorder.calls)) }
        assertEquals(CallReplay.ERROR, other.code)
        val more = assertThrows(RegoException::class.java) { query("r := [lookup(\"alice\").role, dice(1)]").result(impureCalls = CallReplay(recorder.calls)) }
        assertEquals(CallReplay.ERROR, more.code)
        val fewer = CallReplay(recorder.calls + recorder.calls)
        query("r := lookup(\"alice\").role").result(impureCalls = fewer)
        assertEquals(CallReplay.ERROR, assertThrows(RegoException::class.java) { fewer.finish() }.code)
    }
}

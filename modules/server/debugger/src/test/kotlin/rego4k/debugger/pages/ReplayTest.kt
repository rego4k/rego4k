package rego4k.debugger.pages

import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.caches.RegoCache
import rego4k.debugger.IMPURE
import rego4k.debugger.server.Debugger
import rego4k.values.Obj
import rego4k.debugger.replays.Replay
import rego4k.debugger.replays.Recorded
import rego4k.debugger.replays.Command
import rego4k.debugger.recordings.Status
import rego4k.httpsend.httpSend
import rego4k.impure.stdlib
import rego4k.stdlib.stdlib
import java.util.concurrent.atomic.AtomicInteger
import rego4k.re2.Re2Engine

/**
 * Each step replays the query from the start. The replays of a policy with `rand.intn` and `http.send` must give the
 * same steps each time: the page records the results of the calls at the start, and each replay gives them again.
 */
class ReplayTest {
    /** The number of requests of `http.send`. Each request gets a new count, so a second request gives another value. */
    private val requests = AtomicInteger()
    private val rego = Rego(
        Builtins.Pure.stdlib(Re2Engine) + Builtins.Impure.stdlib + Builtins.httpSend { Response(OK).header("Content-Type", "application/json").body("""{"count": ${requests.incrementAndGet()}}""") },
        cache = RegoCache(),
    )
    private val page = DebuggerPage(Debugger(rego))

    @Test
    fun `the replays of rand_intn and http_send give the same steps each time, with one call of each builtin`() {
        page.debug(IMPURE, "x := data.app")
        assertEquals(1, requests.get())
        page.clickUntil("step_back", "step 1:")
        val steps = generateSequence { page.click("step_into"); page.status().takeIf { it.startsWith("Paused") } }.toList()
        page.click("continue")
        val result = page.text("result")
        assertTrue(result.contains("\"count\": 1")) { result }

        // Step back to the start, and step to the end again: each step is a new replay.
        repeat(steps.size + 1) { page.click("step_back") }
        assertEquals("Paused at step 1: Enter x = data.app", page.status())
        assertEquals(steps, generateSequence { page.click("step_into"); page.status().takeIf { it.startsWith("Paused") } }.toList())
        page.click("continue")
        assertEquals(result, page.text("result"))
        assertEquals(1, requests.get())
    }

    @Test
    fun `two calls of rand_intn with the same args give the same number, as in one query of OPA`() {
        page.debug(IMPURE, "x := data.app.numbers")
        page.click("continue")
        val numbers = Regex("\\d+").findAll(page.texts("#result .row:not(.parent) .value").joinToString(" ")).map { it.value }.toList()
        assertEquals(3, numbers.size) { numbers.toString() }
        assertEquals(numbers[0], numbers[2])
    }

    @Test
    fun `a replay walks at most a million steps`() {
        val query = rego.compile(emptyMap()).prepare("x := count([y | some y in numbers.range(1, 400000)])")
        val recorded = Recorded.record(rego, query, null, Obj.EMPTY)
        val snapshot = Replay(query, null, Obj.EMPTY, recorded, emptySet()).pause(current = 2_000_000, Command.SHOW)
        assertEquals(Status.FAILED, snapshot.status)
        assertEquals("the debugger walks at most ${Replay.MAX_STEPS} steps of an evaluation", snapshot.error)
    }
}

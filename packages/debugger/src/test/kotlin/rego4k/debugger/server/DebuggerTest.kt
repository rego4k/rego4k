package rego4k.debugger.server

import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Method.PUT
import org.http4k.core.Request
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.NOT_FOUND
import org.http4k.core.Status.Companion.NO_CONTENT
import org.http4k.core.Status.Companion.OK
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.debugger.DATA
import rego4k.debugger.INDEXED
import rego4k.debugger.INPUT
import rego4k.debugger.MADE
import rego4k.debugger.POLICY
import rego4k.debugger.pages.Pages
import rego4k.debugger.sessions.Sessions
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.stdlib.stdlib
import rego4k.values.Arr
import rego4k.values.Bool
import rego4k.values.Null
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.Str
import java.time.Duration

/** The API of the debugger, with the server in memory. Each test steps through [POLICY]. */
class DebuggerTest {
    private val debugger = Debugger(Rego(Builtins.stdlib), Pages(), Sessions(limit = 4, idle = Duration.ofMinutes(1)))

    /** The id of the last session that [start] started. */
    private var session = ""

    @Test
    fun `a session pauses at the first step, with the documents`() {
        val first = start("data.app.allow")
        assertEquals("paused", first.text("status"))
        assertEquals(1, first.int("steps"))
        assertEquals("Enter query", first.event().text("text"))
        assertEquals(JsonReader.parse(INPUT), first["input"])
        assertEquals(JsonReader.parse(DATA), first["data"])
    }

    @Test
    fun `step into pauses at each step, and step over does not pause in a node`() {
        start("data.app.allow")
        val expr = send("step_into")
        assertEquals("| Enter expr x := data.app.allow", expr.event().text("text"))
        assertEquals(2, expr.int("steps"))
        val exit = send("step_over")
        assertEquals("| Exit expr x := data.app.allow {x: true}", exit.event().text("text"))
        assertTrue(exit.int("steps") > 10) { "the steps of the rule ran without a pause" }
    }

    @Test
    fun `continue pauses at a breakpoint, with the bindings and the last read of the input`() {
        start("data.app.allow", breakpoints = listOf(7))
        val paused = send("continue")
        val location = paused.event()["location"] as Obj
        assertEquals(7, location.int("row"))
        assertEquals("role in data.admins", location.text("text"))
        assertEquals(Str("dev"), paused.obj("bindings")["role"])
        val read = paused.obj("read")
        assertEquals("input", read.text("root"))
        assertEquals(Arr(Str("user"), Str("roles")), read["path"])
        assertEquals(Obj.of("root" to Str("input"), "path" to Arr(Str("user"), Str("roles"))), read["examined"])
    }

    @Test
    fun `a read into the data has its path`() {
        start("data.app.allow", breakpoints = listOf(7))
        send("continue")
        val read = send("step_into").obj("read")
        assertEquals("data", read.text("root"))
        assertEquals(Arr(Str("admins")), read["path"])
    }

    @Test
    fun `a read of a local var has its path in the input`() {
        start("data.app.deny", breakpoints = listOf(12))
        send("continue")
        val read = send("step_into").obj("read")
        assertEquals("item", read.text("root"))
        assertEquals(Arr(Str("price")), read["path"])
        assertEquals(Obj.of("root" to Str("input"), "path" to Arr(Str("items"), Num(0), Str("price"))), read["examined"])
        assertEquals(Bool.FALSE, read["made"])
    }

    @Test
    fun `step out pauses after the node that holds the step, and a change of the breakpoints applies at once`() {
        start("data.app.allow", breakpoints = listOf(7))
        val inRule = send("continue").event().int("depth")
        assertEquals(NO_CONTENT, debugger(Request(PUT, "/api/sessions/$session/breakpoints").body("[]")).status)
        val out = send("step_out").event()
        assertEquals(inRule - 1, out.int("depth"))
        assertTrue(out.text("text").trimStart('|', ' ').startsWith("Exit rule policy.rego:5")) { out.text("text") }
    }

    @Test
    fun `the output document grows while the rules make it`() {
        start("data.app", breakpoints = listOf(13))
        val atMessage = send("continue")
        assertEquals(Obj.of("app" to Obj.of("allow" to Bool.TRUE)), atMessage["output"])
        // The compiler divides the expression on line 13 into two expressions: the call, then the assignment.
        val done = generateSequence { send("continue") }.first { it.text("status") != "paused" }
        assertEquals("done", done.text("status"))
        val deny = Arr(Str("item b costs too much"))
        assertEquals(Obj.of("app" to Obj.of("allow" to Bool.TRUE, "deny" to deny)), done["output"])
        assertEquals(Arr(Str("app"), Str("deny")), done["changed"])
        val result = ((done["results"] as Arr)[0] as Obj).obj("x")
        assertEquals(deny, result["deny"])
    }

    @Test
    fun `the first step is the port of the query node`() {
        assertEquals("query", start("data.app.allow").event().text("node"))
    }

    @Test
    fun `the rule index skips the rules whose conditions cannot hold`() {
        start("data.app.allow", policy = INDEXED)
        val index = stepUntil(Regex("Index data.app.allow")).event()
        assertEquals("| | Index data.app.allow: evaluates 1 of 2 rules, skips policy.rego:4", index.text("text"))
        assertEquals(listOf(4), (index["skipped"] as Arr).map { (it as Obj).int("row") })
    }

    @Test
    fun `a read of a part of a value that the policy made shows the part of the input`() {
        start("data.app.merged", policy = MADE)
        val read = stepUntil(Regex("Read m.roles\\[0]")).obj("read")
        assertEquals(Bool.TRUE, read["made"])
        assertEquals(Obj.of("root" to Str("input"), "path" to Arr(Str("user"), Str("roles"), Num(0))), read["examined"])
    }

    @Test
    fun `a read of an input that a with modifier replaced shows no part of the input`() {
        start("data.app.replaced", policy = MADE)
        val read = stepUntil(Regex("Read input.user.roles")).obj("read")
        assertEquals(Bool.TRUE, read["made"])
        assertEquals(Null, read["examined"])
    }

    @Test
    fun `two sessions step one at a time, each in its own evaluation`() {
        start("data.app.allow")
        val first = session
        start("data.app.deny")
        assertEquals("| Enter expr x := data.app.allow", send("step_into", first).event().text("text"))
        assertEquals("| Enter expr x := data.app.deny", send("step_into").event().text("text"))
    }

    @Test
    fun `a command to a session that the server does not hold is not found`() {
        val response = debugger(Request(POST, "/api/sessions/unknown/commands").body("""{"command": "step_into"}"""))
        assertEquals(NOT_FOUND, response.status)
    }

    @Test
    fun `stop ends the session`() {
        start("data.app.allow")
        assertEquals("stopped", send("stop").text("status"))
        assertEquals("stopped", send("step_into").text("status"))
    }

    @Test
    fun `a module with an error is a bad request`() {
        val response = debugger(Request(POST, "/api/sessions").body(startBody("package app\nallow if {", "data.app.allow", emptyList())))
        assertEquals(BAD_REQUEST, response.status)
        assertTrue(response.bodyString().contains("rego_parse_error")) { response.bodyString() }
    }

    @Test
    fun `the server serves the page`() {
        val page = debugger(Request(GET, "/"))
        assertEquals(OK, page.status)
        assertTrue(page.bodyString().contains("<title>rego4k debugger</title>"))
        assertEquals(OK, debugger(Request(GET, "/debugger.js")).status)
        assertEquals(OK, debugger(Request(GET, "/debugger.css")).status)
    }

    private fun start(query: String, breakpoints: List<Int> = emptyList(), policy: String = POLICY): Obj =
        call(Request(POST, "/api/sessions").body(startBody(policy, "x := $query", breakpoints))).also { session = it.text("session") }

    private fun send(command: String, id: String = session): Obj =
        call(Request(POST, "/api/sessions/$id/commands").body(JsonWriter.write(Obj.of("command" to Str(command))).toString()))

    /** Steps into the evaluation until the text of the event matches [text]. */
    private fun stepUntil(text: Regex): Obj = generateSequence { send("step_into") }.first {
        check(it.text("status") == "paused") { "the evaluation ended before a step that matches $text" }
        text.containsMatchIn(it.event().text("text"))
    }

    private fun call(request: Request): Obj {
        val response = debugger(request)
        assertEquals(OK, response.status, response.bodyString())
        return JsonReader.parse(response.bodyString()) as Obj
    }
}

private fun startBody(policy: String, query: String, breakpoints: List<Int>) = JsonWriter.write(
    Obj.of(
        "modules" to Obj.of("policy.rego" to Str(policy)),
        "query" to Str(query),
        "input" to Str(INPUT),
        "data" to Str(DATA),
        "breakpoints" to Arr(breakpoints.map { Obj.of("file" to Str("policy.rego"), "row" to Num(it)) }),
    ),
).toString()

private fun Obj.text(key: String) = (this[key] as Str).value
private fun Obj.int(key: String) = (this[key] as Num).toIntOrNull()!!
private fun Obj.obj(key: String) = this[key] as Obj
private fun Obj.event() = obj("event")


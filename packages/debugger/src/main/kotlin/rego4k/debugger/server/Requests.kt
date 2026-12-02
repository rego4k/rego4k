package rego4k.debugger.server

import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.debugger.sessions.Breakpoint
import rego4k.debugger.sessions.Command
import rego4k.encodings.JsonReader
import rego4k.values.Arr
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value

// The bodies of the requests of the API of the debugger. Each reader throws an IllegalArgumentException if the body is
// not correct.

/**
 * The body of `POST /api/sessions`:
 *
 * ```json
 * {
 *   "modules": {"policy.rego": "package app ..."},
 *   "query": "data.app.allow",
 *   "input": "{\"user\": \"bob\"}",
 *   "data": "{}",
 *   "breakpoints": [{"file": "policy.rego", "row": 7}]
 * }
 * ```
 *
 * The `input` and the `data` are JSON text, so that a number keeps its exact text. An empty `input` is no input, and an
 * empty `data` is `{}`. Only `modules` and `query` are necessary.
 */
class StartRequest(
    val modules: Map<RegoFileName, RegoFile>,
    val query: String,
    val input: Value?,
    val data: Value,
    val breakpoints: Set<Breakpoint>,
) {
    companion object {
        fun read(body: String): StartRequest {
            val request = parse(body, "the request") as? Obj ?: throw IllegalArgumentException("the request is not an object")
            val modules = request["modules"] as? Obj ?: throw IllegalArgumentException("the request has no modules")
            return StartRequest(
                modules.entries.associate { (name, source) -> RegoFileName(text(name, "a module name")) to RegoFile(text(source, "a module")) },
                text(request["query"], "the query"),
                document(request["input"], "the input"),
                document(request["data"], "the data") ?: Obj.EMPTY,
                breakpoints(request["breakpoints"] ?: Arr.EMPTY),
            )
        }
    }
}

/** The command of the body `{"command": "step_over"}` of `POST /api/sessions/{id}/commands`. */
fun readCommand(body: String): Command {
    val name = text((parse(body, "the request") as? Obj)?.get("command"), "the command")
    return Command.entries.firstOrNull { it.name.lowercase() == name } ?: throw IllegalArgumentException("unknown command: $name")
}

/** The breakpoints of the body `[{"file": "policy.rego", "row": 7}]` of `PUT /api/sessions/{id}/breakpoints`. */
fun readBreakpoints(body: String): Set<Breakpoint> = breakpoints(parse(body, "the breakpoints"))

private fun breakpoints(v: Value): Set<Breakpoint> {
    val items = v as? Arr ?: throw IllegalArgumentException("the breakpoints are not an array")
    return items.map { item ->
        val breakpoint = item as? Obj ?: throw IllegalArgumentException("a breakpoint is not an object")
        val row = (breakpoint["row"] as? Num)?.toIntOrNull() ?: throw IllegalArgumentException("a breakpoint has no row")
        Breakpoint(text(breakpoint["file"], "the file of a breakpoint"), row)
    }.toSet()
}

/** The document in the JSON text [v], or null if the text is empty or not there. The [name] is for the message. */
private fun document(v: Value?, name: String): Value? = text(v ?: Str(""), name).takeIf { it.isNotBlank() }?.let { parse(it, name) }

private fun text(v: Value?, name: String): String = (v as? Str)?.value ?: throw IllegalArgumentException("$name is not a string")

private fun parse(json: String, name: String): Value = try {
    JsonReader.parse(json)
} catch (e: JsonReader.JsonError) {
    throw IllegalArgumentException("$name is not JSON: ${e.message}")
}

package rego4k.debugger.signals

import rego4k.debugger.replays.Breakpoint
import rego4k.debugger.replays.Recorded
import rego4k.debugger.replays.RecordedCall
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.values.Arr
import rego4k.values.Bool
import rego4k.values.Null
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value
import java.time.Instant
import java.time.ZoneId

// The JSON of the signals, as Datastar sends them in the body of a request and as a `datastar-patch-signals` event
// gives them to the page:
//
// {"files": [{"name": "policy.rego", "text": "package app ..."}], "bundle": "", "hashes": [], "focus": 0, "editor": "package app ...",
//  "fileName": "policy.rego", "query": "data.app", "input": "{...}", "closed": [["app"]],
//  "breakpoints": [{"file": "policy.rego", "row": 7}], "step": 12, "recorded": "{\"time\": ...}", "views": {"source": "1f3a"},
//  "open": {"variables": true, "input": false, "n1f3a": true}}
//
// The signal `recorded` is the JSON of the recorded values as one string, or "" if there are none. The page does not
// read it. As a string, it keeps the exact text of each value: a browser can change a number of a value, for example
// 1e400, and a patch of a signal merges the objects of the old and the new value.
//
// The signal `hashes` is an array of objects, for example `[{"name": "policy.rego", "hash": "9f86..."}]`, and not an
// object with a key for each file. A patch of a signal replaces an array, but it merges an object, so an object keeps
// the hashes of the files of the bundle that the page had before.

/** The signals in the JSON text [json]. It throws an [IllegalArgumentException] if the JSON is not correct. */
fun readSignals(json: String): Signals {
    val o = obj(parse(json, "the signals"), "the signals")
    val recorded = text(o["recorded"], "recorded")
    return Signals(
        files = list(o["files"], "files").map { f ->
            val file = obj(f, "a file")
            SourceFile(text(file["name"], "the name of a file"), text(file["text"], "the text of a file"))
        },
        bundle = text(o["bundle"], "bundle"),
        hashes = list(o["hashes"], "hashes").associate { h ->
            val hash = obj(h, "a hash")
            text(hash["name"], "the name of a hash") to text(hash["hash"], "a hash")
        },
        focus = int(o["focus"], "focus"),
        editor = text(o["editor"], "editor"),
        fileName = text(o["fileName"], "fileName"),
        query = text(o["query"], "query"),
        input = text(o["input"], "input"),
        closed = list(o["closed"], "closed").map { folder -> list(folder, "a folder").map { text(it, "a part of a folder") } }.toSet(),
        breakpoints = list(o["breakpoints"], "breakpoints").map { b ->
            val breakpoint = obj(b, "a breakpoint")
            Breakpoint(text(breakpoint["file"], "the file of a breakpoint"), int(breakpoint["row"], "the row of a breakpoint"))
        }.toSet(),
        step = int(o["step"], "step"),
        recorded = recorded.takeIf { it.isNotEmpty() }?.let { readRecorded(obj(parse(it, "recorded"), "recorded")) },
        generatedVars = o["generatedVars"] == Bool.TRUE,
        // Datastar does not send a signal that is an empty object, so no views is no signal.
        views = (o["views"]?.let { obj(it, "views") } ?: Obj.EMPTY).entries.associate { (part, key) -> (part as Str).value to text(key, "the key of a view") },
        open = (o["open"]?.let { obj(it, "open") } ?: Obj.EMPTY).entries.associate { (name, open) -> (name as Str).value to (open == Bool.TRUE) },
    )
}

/** The JSON text of the [signals]. */
fun writeSignals(signals: Signals): String = JsonWriter.write(
    Obj.of(
        "files" to Arr(signals.files.map { Obj.of("name" to Str(it.name), "text" to Str(it.text)) }),
        "bundle" to Str(signals.bundle),
        "hashes" to Arr(signals.hashes.map { (name, hash) -> Obj.of("name" to Str(name), "hash" to Str(hash)) }),
        "focus" to Num(signals.focus),
        "editor" to Str(signals.editor),
        "fileName" to Str(signals.fileName),
        "query" to Str(signals.query),
        "input" to Str(signals.input),
        "closed" to Arr(signals.closed.map { folder -> Arr(folder.map(::Str)) }),
        "breakpoints" to Arr(signals.breakpoints.map { Obj.of("file" to Str(it.file), "row" to Num(it.row)) }),
        "step" to Num(signals.step),
        "recorded" to Str(signals.recorded?.let { JsonWriter.write(recordedJson(it), escapeHtml = false).toString() } ?: ""),
        "generatedVars" to Bool(signals.generatedVars),
        "views" to Obj(signals.views.map { (part, key) -> Str(part) to Str(key) }),
        "open" to Obj(signals.open.map { (name, open) -> Str(name) to Bool(open) }),
    ),
    escapeHtml = false,
).toString()

private fun recordedJson(recorded: Recorded) = Obj.of(
    "time" to Str(recorded.time.toString()),
    "localZone" to Str(recorded.localZone.id),
    "runtime" to recorded.runtime,
    "zoneData" to Str(recorded.zoneData),
    "lastSolution" to (recorded.lastSolution?.let(::Num) ?: Null),
    "calls" to Arr(
        recorded.calls.map { call ->
            when (call) {
                is RecordedCall.Result -> call.value?.let { Obj.of("builtin" to Str(call.builtin), "value" to it) } ?: Obj.of("builtin" to Str(call.builtin))
                is RecordedCall.Error -> Obj.of("builtin" to Str(call.builtin), "error" to Str(call.message), "typeError" to Bool(call.isTypeError))
            }
        },
    ),
)

private fun readRecorded(o: Obj) = Recorded(
    time = Instant.parse(text(o["time"], "the time")),
    localZone = ZoneId.of(text(o["localZone"], "the local zone")),
    runtime = o["runtime"] ?: throw IllegalArgumentException("the record has no runtime"),
    zoneData = text(o["zoneData"], "the version of the zone data"),
    lastSolution = o["lastSolution"]?.takeIf { it != Null }?.let { int(it, "the last solution") },
    calls = list(o["calls"], "the calls").map { c ->
        val call = obj(c, "a call")
        val builtin = text(call["builtin"], "the builtin of a call")
        when (val error = call["error"]) {
            null -> RecordedCall.Result(builtin, call["value"])
            else -> RecordedCall.Error(builtin, text(error, "the error of a call"), call["typeError"] == Bool.TRUE)
        }
    },
)

private fun parse(json: String, name: String): Value = try {
    JsonReader.parse(json)
} catch (e: JsonReader.JsonError) {
    throw IllegalArgumentException("$name is not JSON: ${e.message}")
}

private fun obj(v: Value?, name: String): Obj = v as? Obj ?: throw IllegalArgumentException("$name is not an object")

private fun list(v: Value?, name: String): Arr = v as? Arr ?: throw IllegalArgumentException("$name is not an array")

private fun text(v: Value?, name: String): String = (v as? Str)?.value ?: throw IllegalArgumentException("$name is not a string")

/** An integer. A number such as `5.0` is an integer too: the test driver of Datastar sends each number as a double. */
private fun int(v: Value?, name: String): Int = (v as? Num)?.toIntOrNull() ?: throw IllegalArgumentException("$name is not an integer")

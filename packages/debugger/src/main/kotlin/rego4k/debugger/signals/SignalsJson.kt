package rego4k.debugger.signals

import rego4k.debugger.replays.Breakpoint
import rego4k.debugger.replays.Recorded
import rego4k.debugger.replays.RecordedCall
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.values.Arr
import rego4k.values.Bool
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value
import java.time.Instant
import java.time.ZoneId

// The JSON of the signals, as Datastar sends them in the body of a request and as a `datastar-patch-signals` event
// gives them to the page:
//
// {"modules": [{"name": "policy.rego", "text": "package app ..."}], "tab": 0, "editor": "package app ...",
//  "moduleName": "policy.rego", "query": "data.app", "input": "{...}", "data": "{}",
//  "breakpoints": [{"file": "policy.rego", "row": 7}], "step": 12, "recorded": "{\"time\": ...}"}
//
// The signal `recorded` is the JSON of the recorded values as one string, or "" if there are none. The page does not
// read it. As a string, it keeps the exact text of each value: a browser can change a number of a value, for example
// 1e400, and a patch of a signal merges the objects of the old and the new value.

/** The signals in the JSON text [json]. It throws an [IllegalArgumentException] if the JSON is not correct. */
fun readSignals(json: String): Signals {
    val o = obj(parse(json, "the signals"), "the signals")
    val recorded = text(o["recorded"], "recorded")
    return Signals(
        modules = list(o["modules"], "modules").map { m ->
            val module = obj(m, "a module")
            ModuleSource(text(module["name"], "the name of a module"), text(module["text"], "the text of a module"))
        },
        tab = int(o["tab"], "tab"),
        editor = text(o["editor"], "editor"),
        moduleName = text(o["moduleName"], "moduleName"),
        query = text(o["query"], "query"),
        input = text(o["input"], "input"),
        data = text(o["data"], "data"),
        breakpoints = list(o["breakpoints"], "breakpoints").map { b ->
            val breakpoint = obj(b, "a breakpoint")
            Breakpoint(text(breakpoint["file"], "the file of a breakpoint"), int(breakpoint["row"], "the row of a breakpoint"))
        }.toSet(),
        step = int(o["step"], "step"),
        recorded = recorded.takeIf { it.isNotEmpty() }?.let { readRecorded(obj(parse(it, "recorded"), "recorded")) },
    )
}

/** The JSON text of the [signals]. */
fun writeSignals(signals: Signals): String = JsonWriter.write(
    Obj.of(
        "modules" to Arr(signals.modules.map { Obj.of("name" to Str(it.name), "text" to Str(it.text)) }),
        "tab" to Num(signals.tab),
        "editor" to Str(signals.editor),
        "moduleName" to Str(signals.moduleName),
        "query" to Str(signals.query),
        "input" to Str(signals.input),
        "data" to Str(signals.data),
        "breakpoints" to Arr(signals.breakpoints.map { Obj.of("file" to Str(it.file), "row" to Num(it.row)) }),
        "step" to Num(signals.step),
        "recorded" to Str(signals.recorded?.let { JsonWriter.write(recordedJson(it), escapeHtml = false).toString() } ?: ""),
    ),
    escapeHtml = false,
).toString()

private fun recordedJson(recorded: Recorded) = Obj.of(
    "time" to Str(recorded.time.toString()),
    "localZone" to Str(recorded.localZone.id),
    "runtime" to recorded.runtime,
    "zoneData" to Str(recorded.zoneData),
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

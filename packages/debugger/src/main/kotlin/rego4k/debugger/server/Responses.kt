package rego4k.debugger.server

import rego4k.ast.sources.Location
import rego4k.debugger.recordings.LastRead
import rego4k.debugger.recordings.Snapshot
import rego4k.evaluator.tracers.TraceEvent
import rego4k.values.Arr
import rego4k.values.Bool
import rego4k.values.Null
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value

/**
 * The JSON of a [snapshot], as a Value. A set becomes an array in the JSON text.
 *
 * ```json
 * {
 *   "status": "paused",
 *   "steps": 12,
 *   "event": {"text": "| | Enter expr policy.rego:9 u.admin", "depth": 2, "node": "expr",
 *             "location": {"file": "policy.rego", "row": 9, "col": 2, "text": "u.admin"}},
 *   "bindings": {"u": {"admin": true}},
 *   "read": {"root": "u", "path": ["admin"], "examined": {"root": "input", "path": ["users", 1, "admin"]}, "made": false},
 *   "output": {"app": {"allow": true}},
 *   "changed": ["app", "allow"],
 *   "trace": ["Enter query", "..."],
 *   "results": [],
 *   "error": null
 * }
 * ```
 */
fun snapshotJson(snapshot: Snapshot): Obj = Obj.of(
    "status" to Str(snapshot.status.name.lowercase()),
    "steps" to Num(snapshot.steps),
    "event" to (snapshot.event?.let(::eventJson) ?: Null),
    "bindings" to Obj(snapshot.bindings.map { (name, v) -> Str(name) to v }),
    "read" to (snapshot.read?.let(::readJson) ?: Null),
    "output" to snapshot.output,
    "changed" to (snapshot.changed?.let(::Arr) ?: Null),
    "trace" to Arr(snapshot.trace.map(::Str)),
    "results" to Arr(snapshot.results.map { row -> Obj(row.map { (name, v) -> Str(name) to v }) }),
    "error" to (snapshot.error?.let(::Str) ?: Null),
)

/** The JSON of an [event]. A port has its `node`, and an index has the locations of the rules that it `skipped`. */
private fun eventJson(event: TraceEvent): Obj {
    val json = Obj.of("text" to Str(event.toString()), "depth" to Num(event.depth), "location" to locationJson(event.location))
    return when (event) {
        is TraceEvent.Port -> json.with(Str("node"), Str(event.node.name.lowercase()))
        is TraceEvent.Index -> json.with(Str("skipped"), Arr(event.skipped.map(::locationJson)))
        else -> json
    }
}

private fun readJson(read: LastRead) = Obj.of(
    "root" to Str(read.root),
    "path" to Arr(read.path),
    "examined" to (read.examined?.let { Obj.of("root" to Str(it.root), "path" to Arr(it.path)) } ?: Null),
    "made" to Bool(read.made),
)

private fun locationJson(location: Location?): Value = location?.let {
    Obj.of("file" to Str(it.file), "row" to Num(it.row), "col" to Num(it.col), "text" to Str(it.text.toString()))
} ?: Null

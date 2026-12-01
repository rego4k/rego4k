package rego4k.debugger.recordings

import rego4k.values.Obj
import rego4k.values.SetV
import rego4k.values.Value
import rego4k.values.index

/**
 * The output document while the rules make it: each value that the rules give, at its path in the data document.
 *
 * ```rego
 * allow := true                         # put(["app", "allow"], true): {"app": {"allow": true}}
 * deny contains "x" if input.x          # add(["app", "deny"], "x"): {"app": {"allow": true, "deny": {"x"}}}
 * ```
 */
class OutputDocument {
    /** The document, an object. Its keys are the keys of the data paths of the values. */
    var value: Value = Obj.EMPTY
        private set

    /** Puts [leaf] at [path]. It makes objects for the missing parts of the path. */
    fun put(path: List<Value>, leaf: Value) {
        value = withPath(value, path, leaf)
    }

    /** Adds [member] to the set at [path]. It makes the set if it is not there. */
    fun add(path: List<Value>, member: Value) {
        val set = path.fold(value as Value?) { v, key -> v?.index(key) } as? SetV
        put(path, SetV((set ?: SetV.EMPTY) + member))
    }
}

/** A copy of [v] with [leaf] at [path]. A part of the path that is not an object becomes an object. */
private fun withPath(v: Value?, path: List<Value>, leaf: Value): Value {
    if (path.isEmpty()) return leaf
    val obj = v as? Obj ?: Obj.EMPTY
    return obj.with(path[0], withPath(obj[path[0]], path.subList(1, path.size), leaf))
}

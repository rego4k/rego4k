package rego4k.debugger.replays

/** A breakpoint on the line [row] (1-based) of the module [file]. A replay pauses when a node on the line starts. */
data class Breakpoint(val file: String, val row: Int)

package rego4k.debugger.sessions

/** A breakpoint on the line [row] (1-based) of the module [file]. The evaluation pauses when a node on the line starts. */
data class Breakpoint(val file: String, val row: Int)

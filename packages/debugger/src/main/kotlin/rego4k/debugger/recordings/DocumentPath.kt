package rego4k.debugger.recordings

import rego4k.values.Value

/** A [path] in the document [root]: `input` or `data`. For example, `input.users[1]` is ("input", ["users", 1]). */
data class DocumentPath(val root: String, val path: List<Value>)

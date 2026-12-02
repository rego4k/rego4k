package rego4k.debugger.recordings

import rego4k.values.Value

/**
 * The last read of an evaluation: the [path] in the value of its head var [root], as the policy reads it, and the part
 * of the input or the data that it [examined] (see [DocumentIndex.examined]). If [made] is true, the value of the
 * read is a value that the policy made, for example with `object.union` or `with input as`. Then [examined] is the
 * part of that value that comes from the documents, or null if no part comes from them.
 */
data class LastRead(val root: String, val path: List<Value>, val examined: DocumentPath?, val made: Boolean)

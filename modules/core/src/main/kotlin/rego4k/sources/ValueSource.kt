package rego4k.sources

import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.Value
import rego4k.values.index

/**
 * A source over the complete value [value]. It fetches nothing. Use it to record the reads of a document that the
 * application has already, for example to show in a debugger which parts of the input a policy read.
 */
class ValueSource(private val value: Value) : Source {
    override fun node(path: List<Value>): Node = when (val found = path.fold(value as Value?) { v, key -> v?.index(key) }) {
        null -> Node.Absent
        is Obj -> Node.Object { found.keys }
        is Arr -> Node.Array { found.size }
        else -> Node.Complete(found)
    }
}

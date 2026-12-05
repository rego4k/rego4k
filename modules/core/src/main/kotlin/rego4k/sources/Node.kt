package rego4k.sources

import rego4k.values.Value

/** What a [Source] finds at a path. */
sealed interface Node {
    /** The document has no value at the path. JSON `null` is [Complete] with `Null`. */
    data object Absent : Node

    /** The whole [value] at the path. The source gets no call for a path below it. */
    class Complete(val value: Value) : Node

    /** An object. [keys] gives its keys when the policy needs them, and the source gives the node of each key. */
    class Object(val keys: () -> Set<Value>) : Node

    /** An array. [size] gives its size when the policy needs it, and the source gives the node of each index, a `Num`. */
    class Array(val size: () -> Int) : Node

    /** The [node] that an [ErrorHandling] gave after an error of the source. */
    class Recovered(val node: Node) : Node
}

package rego4k.sources.reads

import rego4k.values.Value

/**
 * One read of a lazy document: the [aspect] of the node at [path] in the document [root] (`input` or `data`), and the
 * [value] that the read gave (see [Aspect]). If the source failed and an `ErrorHandling` gave the node, it is [recovered].
 */
data class Read @JvmOverloads constructor(val root: String, val path: List<Value>, val aspect: Aspect, val value: Value?, val recovered: Boolean = false)

/** The part of a node that an evaluation read. It decides the value of the [Read]. */
enum class Aspect {
    /** There is no node at the path. The read has no value. */
    ABSENT,

    /** The type of an object or an array: its name, as `type_name` gives it. */
    TYPE,

    /** The number of keys or items: a number. */
    SIZE,

    /** The keys of an object: a set. */
    KEYS,

    /** The whole value. It is never a lazy value. */
    VALUE,
}

package rego4k.sources

import rego4k.values.Value

/**
 * Finds the node at a path of a document. The evaluation calls it only for the paths that the policy reads. It is the
 * base of each lazy input and of each lazy part of `data`.
 *
 * A call can block. If it throws an exception, the query stops with the error `source_error`, even without strict
 * errors. The path is never absent because of an error: `not input.blocked` would then allow a request when the source fails.
 *
 * ```
 * val users = Source { path -> if (path.isEmpty()) Node.Object { setOf(Str("name")) } else Node.Complete(Str(directory.name())) }
 * ```
 */
fun interface Source {
    fun node(path: List<Value>): Node
}

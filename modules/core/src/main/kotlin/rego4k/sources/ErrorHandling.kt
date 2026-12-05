package rego4k.sources

import rego4k.values.Value

/**
 * Gives the node at a path when the source fails with an error, or throws the error again. Without a handling, an error
 * stops the query. A default value or an absent path can change a decision: if `not input.blocked` allows a request,
 * [ABSENT] allows it when the source fails. The record of the reads marks each such node (see `Read.recovered`).
 *
 * ```
 * val users = directory.onError(ErrorHandling.byPath(mapOf(listOf(Str("nickname")) to ErrorHandling.ABSENT)))
 * ```
 */
fun interface ErrorHandling {
    fun node(path: List<Value>, error: Exception): Node

    companion object {
        /** Throws the error again, so that the query stops. */
        val FAIL = ErrorHandling { _, error -> throw error }

        /** The path is absent. */
        val ABSENT = ErrorHandling { _, _ -> Node.Absent }

        /** The [value] is at the path. */
        fun default(value: Value) = ErrorHandling { _, _ -> Node.Complete(value) }

        /** The node of the [fallback] at the same path. An error of the [fallback] stops the query. */
        fun fallback(fallback: Source) = ErrorHandling { path, _ -> fallback.node(path) }

        /** The handling of the longest of the [paths] that the path starts with, or [otherwise]. */
        @JvmOverloads fun byPath(paths: Map<List<Value>, ErrorHandling>, otherwise: ErrorHandling = FAIL) = ErrorHandling { path, error ->
            val handling = path.indices.reversed().firstNotNullOfOrNull { paths[path.take(it + 1)] } ?: paths[emptyList()] ?: otherwise
            handling.node(path, error)
        }
    }
}

/** This source, with [handling] for the errors of its nodes. An error of the keys or the size of a node stops the query. */
fun Source.onError(handling: ErrorHandling): Source = Source { path ->
    try {
        node(path)
    } catch (e: Exception) {
        Node.Recovered(handling.node(path, e))
    }
}

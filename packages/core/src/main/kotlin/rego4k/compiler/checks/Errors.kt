package rego4k.compiler.checks

import rego4k.errors.RegoException

/**
 * The errors of one compile. OPA's compiler has stages, and it stops after the first stage that has an error.
 * Some errors, for example "declared var x unused", do not stop the compile. Thus the later stages can find more errors.
 *
 * OPA sorts the errors by their locations. rego4k throws the first error of the sorted list.
 */
internal class CompileErrors {
    private val recoverable = mutableListOf<RegoException>()

    /** Adds errors that do not stop the compile. */
    fun recoverable(errors: List<RegoException>) {
        recoverable += errors
    }

    /** Ends a stage of the compile. If the stage has [errors], throws the first error of the compile. */
    fun stage(errors: List<RegoException>) {
        if (errors.isNotEmpty()) throwFirst(recoverable + errors)
    }

    /** Ends the compile. If it has errors, throws the first error. */
    fun finish() = throwFirst(recoverable)
}

/**
 * Throws the first of [errors] in the order of their locations, as OPA sorts the errors of a compile.
 * If [errors] is empty, this function does nothing.
 */
internal fun throwFirst(errors: List<RegoException>) {
    errors.minWithOrNull(compareBy({ it.location?.file }, { it.location?.row }, { it.location?.col }, { it.message }))?.let { throw it }
}

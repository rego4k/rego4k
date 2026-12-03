package rego4k.compiler.checks

import rego4k.ast.sources.Location
import rego4k.errors.RegoException
import rego4k.optins.Rego4kVolatile

/** OPA's limit on the number of errors of one compile (`CompileErrorLimitDefault`). */
private const val ERROR_LIMIT = 10

/** The error that OPA adds after the errors of a compile that reaches [ERROR_LIMIT]. */
private val limitReached = RegoException(RegoException.COMPILE, "error limit reached")

/**
 * The errors of the compile of modules. OPA's compiler has stages. After a stage with an error, it stops and reports all
 * the errors of the compile. Some errors, for example "declared var x unused", do not stop the compile. Thus the later
 * stages can find more errors.
 *
 * OPA keeps only the first [ERROR_LIMIT] errors, and then stops. It sorts the errors that it keeps.
 */
@Rego4kVolatile class CompileErrors {
    private val errors = mutableListOf<RegoException>()

    /** Adds errors that do not stop the compile. */
    fun recoverable(errors: List<RegoException>) {
        record(errors)
    }

    /** Ends a stage of the compile. If the stage has [errors], throws all the errors of the compile. */
    fun stage(errors: List<RegoException>) {
        record(errors)
        if (errors.isNotEmpty()) throwAll(this.errors)
    }

    /**
     * Ends the compile with the [errors] that only rego4k finds, for example an unsafe var that only the order of rego4k finds.
     * OPA does not have these errors. Thus the errors of OPA come first.
     */
    fun finish(errors: List<RegoException>) {
        throwAll(this.errors)
        throwAll(errors)
    }

    private fun record(errors: List<RegoException>) {
        this.errors += errors.take(ERROR_LIMIT - this.errors.size)
        if (this.errors.size == ERROR_LIMIT) throw sorted(this.errors).let { it.first().with(it.drop(1) + limitReached) }
    }
}

/**
 * Throws all the [errors] of the compile of a query, in OPA's order. If there are more than [ERROR_LIMIT] errors,
 * OPA keeps the first [ERROR_LIMIT] and adds an error. If [errors] is empty, this function does nothing.
 */
@Rego4kVolatile fun throwAll(errors: List<RegoException>) {
    if (errors.isEmpty()) return
    val sorted = sorted(errors)
    throw sorted.first().with(sorted.drop(1).take(ERROR_LIMIT - 1) + if (errors.size > ERROR_LIMIT) listOf(limitReached) else emptyList())
}

/** [errors] in OPA's order: by their locations (file, row, then column), and then by their text. An error without a location comes last. */
private fun sorted(errors: List<RegoException>): List<RegoException> =
    errors.sortedWith(compareBy<RegoException, Location?>(nullsLast(compareBy({ it.file }, { it.row }, { it.col }))) { it.location }.thenBy { it.fullMessage })

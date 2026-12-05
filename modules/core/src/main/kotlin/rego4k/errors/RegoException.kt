package rego4k.errors

import rego4k.ast.sources.Location

/**
 * An error that occurs when rego4k parses, compiles or evaluates Rego. [code] uses the OPA error codes.
 * [details] are the lines that OPA prints after the message, for example the types of a type error. A parse error also
 * has its [parserDetail]: OPA's JSON of the error gives it.
 */
open class RegoException @JvmOverloads constructor(
    val code: String,
    override val message: String,
    val location: Location? = null,
    val details: String? = null,
    private val following: List<RegoException> = emptyList(),
    val parserDetail: ParserErrorDetail? = null,
) : RuntimeException(format(code, message, location, details)) {

    /** All the errors, as OPA reports them: this error, then the errors after it. A parse or a compile can give more than one error. */
    val errors: List<RegoException> get() = listOf(this) + following

    /** The text of all the [errors] as Go's `ast.Errors` writes it, for example `2 errors occurred:` and then one error on each line. */
    val report: String get() =
        if (following.isEmpty()) "1 error occurred: $fullMessage" else "${errors.size} errors occurred:\n" + errors.joinToString("\n") { it.fullMessage }

    /** This error, with the [following] errors after it. */
    fun with(following: List<RegoException>) = RegoException(code, message, location, details, following, parserDetail)

    /** The error in the format `file:row: code: message`, and the [details] on the next lines. OPA prints errors in this format. */
    val fullMessage: String get() = format(code, message, location, details)

    override fun toString() = fullMessage

    companion object {
        const val PARSE = "rego_parse_error"
        const val COMPILE = "rego_compile_error"
        const val UNSAFE_VAR = "rego_unsafe_var_error"
        const val RECURSION = "rego_recursion_error"
        const val TYPE = "rego_type_error"
        const val CONFLICT = "eval_conflict_error"
        const val EVAL_TYPE = "eval_type_error"
        const val BUILTIN = "eval_builtin_error"
        const val INTERNAL = "eval_internal_error"

        /** The source of a lazy document failed. OPA has no such error. */
        const val SOURCE = "source_error"

        /**
         * The text of an error, as OPA writes it. A parse error and a compile error (code `rego_...`) give the [Location.position]
         * of the error. An error of an evaluation gives the string form of the location: in a query, the text of the term.
         */
        private fun format(code: String, message: String, location: Location?, details: String?): String {
            val at = if (code.startsWith("rego_")) location?.position else location?.toString()
            return (if (at != null) "$at: $code: $message" else "$code: $message") + (details?.let { "\n$it" } ?: "")
        }

        fun parse(location: Location?, message: String) = RegoException(PARSE, message, location)

        /** A parse error with OPA's [detail]: the line of the error, with a `^` below the error in [details]. */
        fun parse(location: Location?, message: String, detail: ParserErrorDetail) =
            RegoException(PARSE, message, location, detail.lines, parserDetail = detail)
        fun conflict(location: Location?, message: String) = RegoException(CONFLICT, message, location)
    }
}

package rego4k

import rego4k.ast.Location

/** An error raised while parsing, compiling or evaluating Rego. [code] matches OPA's error codes. */
open class RegoException(val code: String, override val message: String, val location: Location? = null) :
    RuntimeException(if (location != null) "$location: $code: $message" else "$code: $message") {

    /** `file:row: code: message`, as OPA prints errors. */
    val fullMessage: String get() = if (location != null) "$location: $code: $message" else "$code: $message"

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

        fun parse(location: Location?, message: String) = RegoException(PARSE, message, location)
        fun compile(location: Location?, message: String) = RegoException(COMPILE, message, location)
        fun conflict(location: Location?, message: String) = RegoException(CONFLICT, message, location)
    }
}

/**
 * Thrown by builtin implementations. In non-strict mode these make the call undefined; in strict mode
 * they abort evaluation with [RegoException.BUILTIN] (or [RegoException.EVAL_TYPE] for operand type errors).
 */
open class BuiltinException(message: String, val isTypeError: Boolean = false) : RuntimeException(message)

/** Raised for an operand of the wrong type, e.g. `count(1)`. */
class OperandTypeException(message: String) : BuiltinException(message, isTypeError = true)

/** Builtin errors that always halt evaluation regardless of strict mode. */
class BuiltinHalt(val error: RegoException) : RuntimeException(error.message)

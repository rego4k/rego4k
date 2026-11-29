package rego4k

import rego4k.ast.Location

/** An error that occurs when rego4k parses, compiles or evaluates Rego. [code] uses the OPA error codes. */
open class RegoException(val code: String, override val message: String, val location: Location? = null) :
    RuntimeException(if (location != null) "$location: $code: $message" else "$code: $message") {

    /** The error in the format `file:row: code: message`. OPA prints errors in this format. */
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
 * A builtin implementation throws this exception. In non-strict mode, the exception makes the call undefined.
 * In strict mode, the exception stops the evaluation with [RegoException.BUILTIN].
 * For an operand type error, it uses [RegoException.EVAL_TYPE].
 */
open class BuiltinException(message: String, val isTypeError: Boolean = false) : RuntimeException(message)

/** The exception for an operand of the wrong type, for example `count(1)`. */
class OperandTypeException(message: String) : BuiltinException(message, isTypeError = true)

/** A builtin error that always stops the evaluation, in strict mode and in non-strict mode. */
class BuiltinHalt(val error: RegoException) : RuntimeException(error.message)

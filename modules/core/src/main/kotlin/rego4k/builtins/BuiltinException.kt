package rego4k.builtins


/**
 * A builtin implementation throws this exception. In non-strict mode, the exception makes the call undefined.
 * In strict mode, the exception stops the evaluation with [RegoException.BUILTIN].
 * For an operand type error, it uses [RegoException.EVAL_TYPE].
 */
open class BuiltinException @JvmOverloads constructor(message: String, val isTypeError: Boolean = false) : RuntimeException(message)

/** The exception for an operand of the wrong type, for example `count(1)`. */
class OperandTypeException(message: String) : BuiltinException(message, isTypeError = true)

package rego4k.builtins

import rego4k.errors.RegoException

/**
 * A builtin implementation throws this exception. In non-strict mode, the exception makes the call undefined.
 * In strict mode, the exception stops the evaluation with [RegoException.BUILTIN].
 * For an operand type error, it uses [RegoException.EVAL_TYPE].
 */
open class BuiltinException(message: String, val isTypeError: Boolean = false) : RuntimeException(message)

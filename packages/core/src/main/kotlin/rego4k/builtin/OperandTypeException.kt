package rego4k.builtin

/** The exception for an operand of the wrong type, for example `count(1)`. */
class OperandTypeException(message: String) : BuiltinException(message, isTypeError = true)

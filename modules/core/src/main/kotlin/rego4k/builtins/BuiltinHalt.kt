package rego4k.builtins

import rego4k.errors.RegoException

/** A builtin error that always stops the evaluation, in strict mode and in non-strict mode. */
class BuiltinHalt(val error: RegoException) : RuntimeException(error.message)

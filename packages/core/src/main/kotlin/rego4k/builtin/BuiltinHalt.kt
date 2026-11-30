package rego4k.builtin

import rego4k.error.RegoException

/** A builtin error that always stops the evaluation, in strict mode and in non-strict mode. */
class BuiltinHalt(val error: RegoException) : RuntimeException(error.message)

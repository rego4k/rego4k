package rego4k.fuzz.engines

import rego4k.fuzz.comparison.Json
import rego4k.fuzz.comparison.Outcome

/**
 * Reads an error response of OPA: `{"errors": [{"code": ..., "message": ...}]}`, or one error without the list.
 * The outcome is the first error. If the error has no Rego error code, OPA could not run the case.
 *
 * OPA could not run the case for an `eval_internal_error` too. OPA gives this code for a fault of OPA, not of the policy:
 * - A builtin gets an operand that requires evaluation ("built-in function internal.member_3 called with operand 3 that
 *   requires evaluation"). OPA's own text says that this "indicates a bug in OPA". For example, a lazy `with` value
 *   gets to a builtin, or the query compiler puts an expression before the expression that binds its var.
 * - The query compiler does not remove `print` from the domain of `every`. Then the evaluator finds no builtin
 *   `print`: "unsupported built-in: print".
 *
 * The same fault gives a `rego_type_error` if such a call of `print` has more than one argument: "print: arity
 * mismatch". `print` accepts any number of arguments, so only this fault gives the error.
 *
 * rego4k does not copy these faults. It evaluates such a case as the language specifies.
 *
 * OPA could not run the case either if the base data and a rule are at the same path ("conflicting rule for data path").
 * `opa eval` gives this compile error, and the server rejects the data. rego4k gets the data only when it evaluates a
 * query, so the base data wins (see "A rule and base data at the same path" in the divergences of the site).
 */
internal fun opaFailure(response: Json.Object): Outcome {
    val error = ((response["errors"] as Json.Array?)?.items?.firstOrNull() ?: response) as Json.Object
    val code = (error["code"] as Json.Text).value
    val message = (error["message"] as Json.Text).value
    val regoCode = code != INTERNAL_ERROR && !message.startsWith(DATA_CONFLICT) && message != PRINT_IN_EVERY &&
        (code.startsWith("rego_") || code.startsWith("eval_"))
    return if (regoCode) Outcome.Failure(code, message) else Outcome.Unsupported("$code: $message")
}

private const val INTERNAL_ERROR = "eval_internal_error"

private const val PRINT_IN_EVERY = "print: arity mismatch"

private const val DATA_CONFLICT = "conflicting rule for data path"

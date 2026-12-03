package rego4k.fuzz.comparison

/** Two outcomes of a case that do not agree. It is the result of [differenceOf]. */
data class Difference(val kind: DifferenceKind, val rego4k: Outcome, val opa: Outcome) {
    /**
     * Groups the differences that probably have the same cause. It holds the kind, the error codes and the start of
     * the error message of rego4k, without quoted text, names and numbers.
     */
    val signature: String get() = listOfNotNull(kind.name, (rego4k as? Outcome.Failure)?.let { "${it.code}: ${anonymous(it.message)}" },
        (opa as? Outcome.Failure)?.code).joinToString(" | ")

    private fun anonymous(message: String) = message.lineSequence().first().substringBefore('(').replace(Regex("'[^']*'"), "_")
        .replace(Regex("var [^ ]+"), "var _").replace(Regex("[a-z_.]*\\d+"), "N").take(40)
}

/** The kinds of difference, in the order of their importance. */
enum class DifferenceKind {
    /** rego4k gives an error, and OPA gives solutions. */
    REGO4K_ERROR,
    /** Both engines give solutions, but the solutions have different values. */
    VALUES,
    /** The solutions have the same values, but a solution occurs a different number of times. */
    DUPLICATES,
    /** OPA gives an error, and rego4k gives solutions. */
    OPA_ERROR,
    /** Both engines give an error, but the error codes are not the same. */
    ERROR_CODES,
    /** Both engines give a builtin error with the same code, but the messages are not the same. */
    MESSAGES,
    /** The solutions have the same values, but the JSON text of a number is not the same, for example `1.0` and `1`. */
    JSON_TEXT,
}

/**
 * Returns the difference between the outcomes, or null if they agree or if one engine could not run the case.
 * The messages of two errors must agree only for a builtin error (`eval_builtin_error` and `eval_type_error`), because
 * the messages of the compiler and of conflicts hold names of files and lines that the engines give differently.
 */
fun differenceOf(rego4k: Outcome, opa: Outcome): Difference? {
    val kind = when {
        rego4k is Outcome.Unsupported || opa is Outcome.Unsupported -> null
        rego4k is Outcome.Solutions && opa is Outcome.Solutions -> when {
            rego4k == opa -> null
            rego4k.values == opa.values -> DifferenceKind.JSON_TEXT
            rego4k.values.toSet() == opa.values.toSet() -> DifferenceKind.DUPLICATES
            else -> DifferenceKind.VALUES
        }
        rego4k is Outcome.Failure && opa is Outcome.Failure -> when {
            rego4k.code != opa.code -> DifferenceKind.ERROR_CODES
            rego4k.code in BUILTIN_ERRORS && canonical(rego4k.message) != canonical(opa.message) -> DifferenceKind.MESSAGES
            else -> null
        }
        rego4k is Outcome.Failure -> DifferenceKind.REGO4K_ERROR
        else -> DifferenceKind.OPA_ERROR
    }
    return kind?.let { Difference(it, rego4k, opa) }
}

/**
 * The [message] with the fields of each Go struct type in the order of their text. jwx makes the struct type of its
 * probe of a JWK from a Go map. Thus OPA names its fields in a random order, for example
 * `struct { D jsontext.Value ...; Kty string ... }` in one run and `struct { Kty string ...; D jsontext.Value ... }` in the next run.
 */
private fun canonical(message: String) = GO_STRUCT.replace(message) { m -> "struct { ${m.groupValues[1].split("; ").sorted().joinToString("; ")} }" }

private val GO_STRUCT = Regex("struct \\{ ([^{}]*) \\}")

/** The codes of builtin errors. Only for these codes, the comparison also compares the messages. */
val BUILTIN_ERRORS = setOf("eval_builtin_error", "eval_type_error")

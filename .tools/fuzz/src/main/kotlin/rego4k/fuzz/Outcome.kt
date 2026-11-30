package rego4k.fuzz

import rego4k.encodings.JsonWriter
import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.SetV
import rego4k.values.Str
import rego4k.values.Value

/** The result of a [FuzzCase] in one engine. */
sealed interface Outcome {
    /**
     * The solutions of the query. Each row is an object of bindings, in JSON form: a set is an array,
     * and an object key that is not a string is its Rego text. Thus the rows of both engines are comparable.
     */
    data class Solutions(val rows: SetV) : Outcome {
        override fun toString() = rows.toString()
    }

    /** An error. [code] is the OPA error code, for example `rego_unsafe_var_error`. */
    data class Failure(val code: String, val message: String) : Outcome {
        override fun toString() = "$code: $message"
    }

    /** The engine could not run the case, for example because OPA rejects the data and the modules together. */
    data class Unsupported(val reason: String) : Outcome
}

/** Two outcomes of a case. It is the result of [differenceOf]. */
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
    /** Both engines give solutions, but the solutions are not the same. */
    VALUES,
    /** OPA gives an error, and rego4k gives solutions. */
    OPA_ERROR,
    /** Both engines give an error, but the error codes are not the same. */
    ERROR_CODES,
}

/** Returns the difference between the outcomes, or null if they agree or if one engine could not run the case. */
fun differenceOf(rego4k: Outcome, opa: Outcome): Difference? {
    val kind = when {
        rego4k is Outcome.Unsupported || opa is Outcome.Unsupported -> null
        rego4k is Outcome.Solutions && opa is Outcome.Solutions -> if (rego4k == opa) null else DifferenceKind.VALUES
        rego4k is Outcome.Failure && opa is Outcome.Failure -> if (rego4k.code == opa.code) null else DifferenceKind.ERROR_CODES
        rego4k is Outcome.Failure -> DifferenceKind.REGO4K_ERROR
        else -> DifferenceKind.OPA_ERROR
    }
    return kind?.let { Difference(it, rego4k, opa) }
}

/**
 * Converts a value to its JSON form, as OPA does when it writes a result: a set becomes an array, and an object key
 * that is not a string becomes the JSON text of its JSON form.
 */
fun jsonForm(v: Value): Value = when (v) {
    is SetV -> Arr(v.map(::jsonForm))
    is Arr -> Arr(v.items.map(::jsonForm))
    is Obj -> Obj(v.entries.map { (k, x) -> Str(if (k is Str) k.value else JsonWriter.write(jsonForm(k), escapeHtml = false).toString()) to jsonForm(x) })
    else -> v
}

package rego4k.fuzz.comparison

/** The result of a [rego4k.fuzz.FuzzCase] in one engine. */
sealed interface Outcome {
    /**
     * The solutions of the query, as a multiset: the order has no effect, but duplicates count. Each row is the
     * canonical [Json] text of one object of bindings, as the engine writes it. Thus `1.0` and `1` are not the same.
     */
    class Solutions(rows: List<String>) : Outcome {
        val rows: List<String> = rows.sorted()

        /** The rows with the value of each number in place of its text, so that `1.0` and `1` are the same. */
        val values: List<String> get() = rows.map { Json.parse(it).text(exactNumbers = false) }.sorted()

        override fun equals(other: Any?) = other is Solutions && rows == other.rows
        override fun hashCode() = rows.hashCode()
        override fun toString() = rows.joinToString(",", "[", "]")
    }

    /** An error. [code] is the OPA error code, for example `rego_unsafe_var_error`. */
    data class Failure(val code: String, val message: String) : Outcome {
        override fun toString() = "$code: $message"
    }

    /** The engine could not run the case, for example because OPA rejects the data and the modules together. */
    data class Unsupported(val reason: String) : Outcome
}

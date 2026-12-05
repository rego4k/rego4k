package rego4k.signing.verifier

import rego4k.encodings.JsonWriter
import rego4k.values.*

/** What a decision asks the policy: the value of an [Entrypoint], or the solutions of a query [Text]. */
sealed interface Query {
    /** The source of the Rego query that the engine evaluates. */
    val source: String

    /** The output of the query, from its [solutions]. Null if the output is undefined. */
    fun output(solutions: List<Map<String, Value>>): Value?

    /**
     * The value of the rule at a [path] of `data`, as an OPA entrypoint: `authz/allow` is `data.authz.allow`. The
     * empty path is all of `data`, as in OPA's Data API. As there, a part that is an integer is a number: `lists/names/0`
     * is the first item of `data.lists.names`.
     * The output is the value, or undefined.
     */
    data class Entrypoint(val path: String) : Query {
        override val source = "$OUTPUT = data" + path.split('/').filter { it.isNotEmpty() }.joinToString("") { "[${JsonWriter.write(key(it))}]" }

        override fun output(solutions: List<Map<String, Value>>): Value? = solutions.firstOrNull()?.get(OUTPUT)

        private companion object {
            const val OUTPUT = "__output__"
            val INTEGER = Regex("[+-]?[0-9]+")

            /** The key of a [part] of a path: a number if Go's `strconv.Atoi` reads it, or else a string. */
            fun key(part: String): Value = (if (INTEGER.matches(part)) part.toLongOrNull() else null)?.let { Num(it) } ?: Str(part)
        }
    }

    /**
     * A Rego query, for example `user := input.user; data.roles[user][_] == "admin"`. The output is an array with one
     * object for each solution. The object holds the bindings of the vars of the query, as in the result of `opa eval`.
     */
    data class Text(override val source: String) : Query {
        override fun output(solutions: List<Map<String, Value>>): Value =
            Arr(solutions.map { solution -> Obj(solution.map { (name, value) -> Str(name) to value }) })
    }
}

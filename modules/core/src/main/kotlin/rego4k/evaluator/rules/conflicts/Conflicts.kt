package rego4k.evaluator.rules.conflicts

import rego4k.ast.sources.Location
import rego4k.ast.sources.compareLocations
import rego4k.errors.RegoException
import rego4k.optins.Rego4kVolatile
import rego4k.values.RegoText
import rego4k.values.Value

/**
 * The values of the rules of a complete rule or a function that conflict, as OPA lists them in the message of a
 * conflict (`conflicts.go`). When a conflict occurs, the evaluator evaluates the rules again and [add]s each value.
 * Then [error] gives the message with a line for each value and the location of its rule.
 *
 * ```rego
 * allow := 1 if input.a
 * allow := 1 if input.b
 * allow := 2 if input.c
 * # With a, b and c true: "rule data.example.allow produced conflicting values:\n  1 at policy.rego:1\n  2 at policy.rego:3"
 * ```
 */
@Rego4kVolatile class Conflicts {
    /** The first value, then each value that is not equal to it, with the location of its rule. */
    private val values = ArrayList<Pair<Location?, Value>>()

    /** True if more than [MAX] values conflict. Then the evaluator stops, and the message ends with `...`. */
    var full = false
        private set

    /**
     * Adds the [value] of the rule at [location], if it is the first value or if it is not equal to the first value.
     * Returns false if the evaluation of the rule must stop: the value conflicts, or the list is [full].
     */
    fun add(location: Location?, value: Value): Boolean {
        if (values.isNotEmpty() && values[0].second == value) return true
        if (values.size == MAX) {
            full = true
            return false
        }
        values += location to value
        return values.size == 1
    }

    /**
     * The [conflict] with a line for each value, in the order of the locations of the rules. If the evaluation did not
     * give two values again, for example because of an impure builtin, it is the [conflict] with no change.
     */
    fun error(conflict: RegoException): RegoException {
        if (values.size < 2) return conflict
        val lines = values.sortedWith { a, b -> compareLocations(a.first, b.first) }.map { (location, value) ->
            "\n  ${text(value)} at ${location?.position ?: "<unknown>"}"
        }
        val message = conflict.message + ":" + lines.joinToString("") + if (full) "\n  ..." else ""
        return RegoException.conflict(conflict.location, message)
    }

    private companion object {
        /** The maximum number of values in the message. */
        const val MAX = 10

        /** The maximum number of code points of the text of a value. */
        const val MAX_TEXT = 80

        /**
         * The [value] as OPA's text of a stack frame gives it (`frameText`): the Rego text with one space for each run
         * of spaces, and with `...` after [MAX_TEXT] code points. The Rego text escapes each other space character.
         */
        fun text(value: Value): String {
            val text = RegoText.format(value).split(' ').filter { it.isNotEmpty() }.joinToString(" ")
            if (text.codePointCount(0, text.length) <= MAX_TEXT) return text
            return text.substring(0, text.offsetByCodePoints(0, MAX_TEXT)) + "..."
        }
    }
}

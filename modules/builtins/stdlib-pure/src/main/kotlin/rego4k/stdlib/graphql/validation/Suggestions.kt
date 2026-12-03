package rego4k.stdlib.graphql.validation

import rego4k.stdlib.codepoints.cps
import rego4k.optins.Rego4kVolatile

/**
 * The [options] that are near to the [input], sorted by their lexical distance to the input, as gqlparser's `SuggestionList`.
 * The sort is stable. Go's sort is stable only for 12 or fewer options, so the order of equal distances can be different for more options.
 */
@Rego4kVolatile fun suggestionList(input: String, options: List<String>): List<String> {
    val threshold = maxOf(input.toByteArray().size * 4 / 10 + 1, 1)
    return options.map { it to lexicalDistance(input, it) }.filter { it.second <= threshold }.sortedBy { it.second }.map { it.first }
}

/** `<prefix> "a", "b", or "c"?` for the suggestions of [typed] in [options], with a leading space, or an empty string if there are none. */
@Rego4kVolatile fun suggestQuoted(prefix: String, typed: String, options: List<String>): String =
    suggestionList(typed, options).let { if (it.isEmpty()) "" else " $prefix ${quotedOrList(it)}?" }

/** `"a", "b", or "c"` for the first 5 items, as gqlparser's `QuotedOrList`. Two items give `"a" or "b"`. */
@Rego4kVolatile fun quotedOrList(items: List<String>): String {
    val first = items.take(5).map { "\"$it\"" }
    if (first.size == 2) return "${first[0]} or ${first[1]}"
    return first.withIndex().joinToString("") { (i, item) -> if (i == 0) item else if (i == first.size - 1) ", or $item" else ", $item" }
}

/**
 * The number of edits (insertions, deletions and substitutions of a code point) from [a] to [b], as gqlparser's `lexicalDistance`.
 * A change of case only is one edit.
 */
private fun lexicalDistance(a: String, b: String): Int {
    if (a == b) return 0
    val x = a.cps().map { Character.toLowerCase(it) }
    val y = b.cps().map { Character.toLowerCase(it) }
    if (x == y) return 1
    var previous = IntArray(y.size + 1) { it }
    for (i in x.indices) {
        val current = IntArray(y.size + 1)
        current[0] = i + 1
        for (j in y.indices) current[j + 1] = minOf(previous[j + 1] + 1, current[j] + 1, previous[j] + if (x[i] == y[j]) 0 else 1)
        previous = current
    }
    return previous[y.size]
}

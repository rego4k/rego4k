package rego4k.evaluator.rules.indexes.conditions

import rego4k.ast.terms.*
import rego4k.values.Str

// The conditions of `glob.match` (`updateGlobMatch` in OPA's `v1/ast/index.go`).

/** The var of a `*` segment of a glob pattern (OPA's `globwildcard`). It matches any segment. */
private val GLOB_WILDCARD = Var("\$globwildcard")

/**
 * `glob.match(pattern, delimiters, x)` with a constant pattern and an array of constant delimiters (OPA's
 * `updateGlobMatch`): the value that x names must be a string whose segments match the segments of the pattern. A `*`
 * segment matches any segment. OPA does not index a pattern with other special characters.
 */
internal fun RefIndices.updateGlobMatch(operands: List<Term>) {
    val delimiters = globDelimiters(operands[1]) ?: return
    val pattern = (scalarOf(operands[0]) as? Str)?.value ?: return
    val segments = globSegments(pattern, delimiters) ?: return
    val ref = resolveVarToRef(operands[2] as? Var ?: return) ?: return
    insert(RefIndex(table.intern(ref), segments, glob = GlobSplit(delimiters)))
}

/** The delimiters of `glob.match` as one string (OPA's `globDelimiterToString`). An empty array means ".". */
private fun globDelimiters(t: Term): String? {
    val items = (t as? ArrayTerm)?.items ?: return null
    if (items.isEmpty()) return "."
    val strings = items.map { (scalarOf(it) as? Str)?.value ?: return null }
    return strings.joinToString("")
}

/**
 * The segments of a glob [pattern] as an array, or null if a segment has a special character other than a `*` segment
 * (OPA's `globPatternToArray`).
 */
private fun globSegments(pattern: String, delimiters: String): ArrayTerm? {
    val segments = splitEscaped(pattern, delimiters).map { part ->
        if (part == "*") return@map GLOB_WILDCARD
        var escaped = false
        for (c in part) {
            if (c == '\\') {
                escaped = !escaped
                continue
            }
            if (!escaped && c in "[?{*") return null
            escaped = false
        }
        Scalar(Str(part))
    }
    return ArrayTerm(segments)
}

/**
 * The split of a string at the delimiters of `glob.match` (OPA's `valueMapper`). A level of the trie with a condition
 * of `glob.match` also matches the segments of a string value.
 */
internal data class GlobSplit(val delimiters: String) {
    /** The segments of [t] if it is a string. */
    fun segments(t: Term): List<Term>? = (scalarOf(t) as? Str)?.let { s -> splitEscaped(s.value, delimiters).map { Scalar(Str(it)) } }
}

/** Splits [s] at each character of [delimiters] that has no backslash before it (OPA's `splitStringEscaped`). */
private fun splitEscaped(s: String, delimiters: String): List<String> {
    val result = mutableListOf<String>()
    var last = 0
    var escaped = false
    for ((curr, c) in s.withIndex()) {
        if (c == '\\' || escaped) {
            escaped = !escaped
            continue
        }
        if (c in delimiters) {
            result += s.substring(last, curr)
            last = curr + 1
        }
    }
    result += s.substring(last)
    return result
}

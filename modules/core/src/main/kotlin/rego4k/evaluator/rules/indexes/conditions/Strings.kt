package rego4k.evaluator.rules.indexes.conditions

import rego4k.ast.terms.*
import rego4k.ast.traversals.compareTerms
import rego4k.values.Str
import rego4k.optins.Rego4kVolatile

// The conditions of the string builtins: `startswith`, `endswith`, `strings.any_prefix_match` and
// `strings.any_suffix_match` (`v1/ast/index_affix.go` in OPA), and `glob.match` (`updateGlobMatch` in `index.go`).

/** The var of a `*` segment of a glob pattern (OPA's `globwildcard`). It matches any segment. */
private val GLOB_WILDCARD = Var("\$globwildcard")

/**
 * `startswith(ref, "base")` or `endswith(ref, "base")` (OPA's `updateAffix`): the value at the ref must be a string
 * that starts or ends with the constant string base.
 */
@Rego4kVolatile fun RefIndices.updateAffix(operands: List<Term>, affix: Affix, constants: Map<String, Term>) {
    val ref = resolveAndValidateRef(operands[0]) ?: return
    val base = constantOf(operands[1], constants)?.takeIf { scalarOf(it) is Str } ?: return
    insert(RefIndex(table.intern(ref), base, affix))
}

/**
 * `strings.any_prefix_match(ref, bases)` or `strings.any_suffix_match(ref, bases)` (OPA's `updateAnyAffixMatch`):
 * the value at the ref must start or end with one of the bases. The bases are a constant string, or an array or a set
 * of constant strings. Each base is an alternative.
 */
@Rego4kVolatile fun RefIndices.updateAnyAffixMatch(operands: List<Term>, affix: Affix, constants: Map<String, Term>) {
    val ref = resolveAndValidateRef(operands[0]) ?: return
    val base = constantOf(operands[1], constants) ?: return
    if (scalarOf(base) is Str) return insert(RefIndex(table.intern(ref), base, affix))
    val bases = when (base) {
        is ArrayTerm -> base.items
        is SetTerm -> base.items.sortedWith(::compareTerms).distinct()
        else -> return
    }
    if (bases.isEmpty() || bases.any { scalarOf(it) !is Str }) return
    insertAffixes(ref, bases, affix)
}

/** [t], or the constant value of the var [t], or null for a var with no constant value. */
private fun constantOf(t: Term, constants: Map<String, Term>): Term? = if (t is Var) constants[t.name] else t

/**
 * Adds a condition with [affix] for each of the [bases] (OPA's `insertAffixes`). Each base is an alternative, and the
 * alternatives of an affix are terminal (see [Alternation]).
 */
private fun RefIndices.insertAffixes(ref: IndexRef, bases: List<Term>, affix: Affix) {
    val interned = table.intern(ref)
    val ofRef = entries.filter { it.ref == interned }
    var concrete = ofRef.count { !it.isVar }
    val seen = ofRef.filter { it.affix == affix }.mapTo(HashSet()) { it.value }
    count(interned, if (ofRef.isNotEmpty()) bases.size - 1 else bases.size)
    for (base in bases) {
        if (!seen.add(base)) continue
        concrete++
        entries += RefIndex(interned, base, affix)
    }
    if (concrete > 1) alternate(interned, Alternation.TERMINAL)
}

/**
 * `glob.match(pattern, delimiters, x)` with a constant pattern and an array of constant delimiters (OPA's
 * `updateGlobMatch`): the value that x names must be a string whose segments match the segments of the pattern. A `*`
 * segment matches any segment. OPA does not index a pattern with other special characters.
 */
@Rego4kVolatile fun RefIndices.updateGlobMatch(operands: List<Term>) {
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
@Rego4kVolatile data class GlobSplit(val delimiters: String) {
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

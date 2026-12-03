package rego4k.compiler.typecheck.errors

import rego4k.ast.sources.Location
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Term
import rego4k.errors.RegoException
import rego4k.types.FunctionType
import rego4k.types.Type
import rego4k.values.Value
import rego4k.optins.Rego4kVolatile

// The errors of refs that the type checker finds, with the details of OPA (`RefErr...Detail` in `check.go` of OPA).
// [pos] is the index of a term of the ref: 0 is the head. A line of the details shows the ref and a `^` below the term.

/**
 * The key at [pos] of [ref] cannot be a key of the value (`RefErrInvalidDetail` in OPA). [have] is the type of the key,
 * if it is not a constant. [want] is the type of the keys of the value, and [oneOf] are its known keys.
 */
@Rego4kVolatile fun invalidRef(location: Location?, ref: Ref, pos: Int, have: Type?, want: Type?, oneOf: List<Value>, subjects: Map<String, Term>): RegoException {
    val pad = " ".repeat(prefixWidth(ref, pos, subjects) + 1)
    val wanted = when {
        oneOf.isNotEmpty() -> "want (one of): " + oneOf.sorted().distinct().joinToString(" ", "[", "]")
        want == null -> "want (one of): []"
        else -> "want (type): $want"
    }
    val had = if (have != null) "have (type): $have" else "have: ${text(terms(ref)[pos], subjects)}"
    return undefinedRef(location, ref, subjects, listOf("$pad^", pad + had, pad + wanted))
}

/** The constant index at [pos] of [ref] is not in an array of [length] elements (`RefErrIndexOutOfBoundsDetail` in OPA). */
@Rego4kVolatile fun refOutOfBounds(location: Location?, ref: Ref, pos: Int, index: Int, length: Int, subjects: Map<String, Term>): RegoException {
    val pad = " ".repeat(prefixWidth(ref, pos, subjects) + 1)
    return undefinedRef(location, ref, subjects, listOf("$pad^", "${pad}index $index out of bounds for array of length $length"))
}

/**
 * The value at [pos] of [ref] has the type [have], which has no keys (`RefErrUnsupportedDetail` in OPA). If it is a function,
 * the ref uses the function as a value. Go writes an unknown type as `<nil>`.
 */
@Rego4kVolatile fun unsupportedRef(location: Location?, ref: Ref, pos: Int, have: Type?, subjects: Map<String, Term>): RegoException {
    val message = if (have is FunctionType) "function ${text(ref, subjects)} used as reference, not called" else "undefined ref: ${text(ref, subjects)}"
    val lines = listOf(text(ref, subjects), "^".repeat(prefixWidth(ref, pos + 1, subjects)), "have: ${have ?: "<nil>"}")
    return RegoException(RegoException.TYPE, message, location, details(lines))
}

private fun undefinedRef(location: Location?, ref: Ref, subjects: Map<String, Term>, lines: List<String>) =
    RegoException(RegoException.TYPE, "undefined ref: ${text(ref, subjects)}", location, details(listOf(text(ref, subjects)) + lines))

private fun terms(ref: Ref): List<Term> = listOf(ref.head) + ref.path

/** The width of the text of the first [n] terms of [ref]. Go counts the bytes of the UTF-8 text. */
private fun prefixWidth(ref: Ref, n: Int, subjects: Map<String, Term>): Int =
    text(Ref(ref.head, ref.path.take(n - 1)), subjects).toByteArray(Charsets.UTF_8).size

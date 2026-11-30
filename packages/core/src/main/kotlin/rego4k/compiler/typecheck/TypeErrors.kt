package rego4k.compiler.typecheck

import rego4k.ast.Expr
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.sources.Location
import rego4k.ast.terms.*
import rego4k.errors.RegoException
import rego4k.types.Type
import rego4k.values.RegoText
import rego4k.values.Str

// The type errors, with the messages of OPA. The first line of a message is the same as in OPA.

/**
 * A type error. [nilType] is true if an unknown type causes it. Such an error is not reported if a ref or a closure of
 * the same expression has an error, because that error is probably its cause.
 */
internal class TypeError(val error: RegoException, val nilType: Boolean)

internal fun argError(location: Location?, name: String, message: String, have: List<Type?>, want: List<Type?>) = TypeError(
    RegoException(RegoException.TYPE, "$name: $message", location, "\thave: ${types(have)}\n\twant: ${types(want)}"),
    have.any { rego4k.types.isNil(it) },
)

internal fun matchError(location: Location?, left: Type?, right: Type?) = TypeError(
    RegoException(RegoException.TYPE, "match error", location, "\tleft  : ${left ?: "???"}\n\tright : ${right ?: "???"}"),
    rego4k.types.isNil(left) || rego4k.types.isNil(right),
)

internal fun undefinedFunction(location: Location?, name: String) =
    TypeError(RegoException(RegoException.TYPE, "undefined function $name", location), false)

internal fun undefinedRef(location: Location?, ref: Ref, subjects: Map<String, Term>) =
    RegoException(RegoException.TYPE, "undefined ref: ${text(ref, subjects)}", location)

internal fun functionAsRef(location: Location?, ref: Ref, subjects: Map<String, Term>) =
    RegoException(RegoException.TYPE, "function ${text(ref, subjects)} used as reference, not called", location)

private fun types(ts: List<Type?>) = ts.joinToString(", ", "(", ")") { it?.toString() ?: "???" }

/** The location of the error of an expression. */
internal val Expr.errorLocation: Location? get() = location ?: ((kind as? TermExpr)?.term as? Call)?.location

/**
 * [t] as Rego text, as OPA prints a term in an error. A var that the compiler made stands for the term of [subjects] that it
 * replaces, and a local var shows its name without the unique suffix (`x$e0` is `x`).
 */
internal fun text(t: Term, subjects: Map<String, Term>): String = when (t) {
    is Var -> subjects[t.name]?.let { text(it, subjects) } ?: if (t.isWildcard) "_" else t.name.substringBefore('$').ifEmpty { "_" }
    is Scalar -> RegoText.format(t.value)
    is Ref -> text(t.head, subjects) + t.path.joinToString("") { p ->
        val v = (p as? Scalar)?.value
        if (v is Str && IDENTIFIER.matches(v.value)) ".${v.value}" else "[${text(p, subjects)}]"
    }
    is ArrayTerm -> t.items.joinToString(", ", "[", "]") { text(it, subjects) }
    is SetTerm -> if (t.items.isEmpty()) "set()" else t.items.joinToString(", ", "{", "}") { text(it, subjects) }
    is ObjectTerm -> t.entries.joinToString(", ", "{", "}") { (k, v) -> "${text(k, subjects)}: ${text(v, subjects)}" }
    is Call -> refToName(t.op) + t.args.joinToString(", ", "(", ")") { text(it, subjects) }
    is ArrayCompr -> "[${text(t.head, subjects)} | ...]"
    is SetCompr -> "{${text(t.head, subjects)} | ...}"
    is ObjectCompr -> "{${text(t.key, subjects)}: ${text(t.value, subjects)} | ...}"
    is TemplateString -> "\$\"...\""
}

private val IDENTIFIER = Regex("[a-zA-Z_][a-zA-Z0-9_]*")

package rego4k.compiler.typecheck.errors

import rego4k.ast.Expr
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.sources.Location
import rego4k.ast.terms.*
import rego4k.errors.RegoException
import rego4k.types.FunctionType
import rego4k.types.ObjectType
import rego4k.types.SetType
import rego4k.types.ArrayType
import rego4k.types.Type
import rego4k.types.isNil
import rego4k.types.unifies
import kotlin.math.min

// The type errors, with the messages of OPA (`check.go` in OPA).

/**
 * A type error. [nilType] is true if an unknown type causes it. Such an error is not reported if a ref or a closure of
 * the same expression has an error, because that error is probably its cause.
 */
internal class TypeError(val error: RegoException, val nilType: Boolean)

/** An argument or the result of a function in a type error: its [type], and its [name] if the builtin declares one. */
internal class Param(val name: String?, val type: Type?) {
    override fun toString() = named(sprint(type))

    /** [text] with the name of the param before it. */
    fun named(text: String) = if (name == null) text else "$name: $text"

    /** The param with its type elided, if it is too long (`elideType` in OPA). The name counts in the length. */
    fun elided() = if (toString().codePointCount(0, toString().length) <= MAX_ELIDED_TYPE_WIDTH) toString() else named(sprintElided(type, 0))
}

/** The params of [f]: its args, and its result if [withResult] is true. */
internal fun params(f: FunctionType, withResult: Boolean): List<Param> =
    (f.args + if (withResult) listOf(f.result) else emptyList()).mapIndexed { i, t -> Param(f.names.getOrNull(i), t) }

/** An error of the arguments of a call of [name]: the call has arguments of the types [have], and the function wants [want]. */
internal fun argError(location: Location?, name: String, message: String, have: List<Type?>, want: List<Param>) =
    TypeError(argException(location, name, message, have, want), have.any(::isNil))

/** The exception of [argError]. */
internal fun argException(location: Location?, name: String, message: String, have: List<Type?>, want: List<Param>) =
    RegoException(RegoException.TYPE, "$name: $message", location, details(argLines(have, want)))

/**
 * The lines of an argument error (`ArgErrDetail` in OPA). If a line is too long, OPA elides the parts of the types that
 * do not explain the error.
 */
private fun argLines(have: List<Type?>, want: List<Param>): List<String> {
    val lines = listOf("have: " + have.joinToString(", ", "(", ")", transform = ::sprint), "want: " + want.joinToString(", ", "(", ")"))
    if (!tooWide(lines)) return lines
    val haveArgs = have.map(::elideType).toMutableList()
    val wantArgs = want.map(Param::elided).toMutableList()
    for (i in 0 until min(have.size, want.size)) {
        val (h, w) = diffArg(have[i], want[i])
        haveArgs[i] = h
        wantArgs[i] = w
    }
    return listOf("have: " + haveArgs.joinToString(", ", "(", ")"), "want: " + wantArgs.joinToString(", ", "(", ")"))
}

/** An argument and the type that the function wants, side by side. Only an argument that the function does not accept shows a difference. */
private fun diffArg(have: Type?, want: Param): Pair<String, String> =
    if (have != null && want.type != null && unifies(have, want.type)) elideType(have) to want.elided()
    else sprintDiff(have, want.type).let { (h, w) -> h to want.named(w) }

/** The terms of an `=` do not unify (`UnificationErrDetail` in OPA). */
internal fun matchError(location: Location?, left: Type?, right: Type?): TypeError {
    var l = sprint(left)
    var r = sprint(right)
    if (tooWide(listOf("left  : $l", "right : $r"))) sprintDiff(left, right).let { (a, b) -> l = a; r = b }
    val hint = sharedCompositeKind(left, right)?.let {
        "hint  : both sides are $it but their types differ, so they can never be equal (see https://www.openpolicyagent.org/docs/errors/rego-type-error/match-error)"
    }
    return TypeError(RegoException(RegoException.TYPE, "match error", location, details(listOfNotNull("left  : $l", "right : $r", hint))), isNil(left) || isNil(right))
}

/** The plural name of the kind of [a] and [b], if both are objects, arrays or sets. */
private fun sharedCompositeKind(a: Type?, b: Type?): String? = when {
    a is ObjectType && b is ObjectType -> "objects"
    a is ArrayType && b is ArrayType -> "arrays"
    a is SetType && b is SetType -> "sets"
    else -> null
}

internal fun undefinedFunction(location: Location?, name: String) =
    TypeError(RegoException(RegoException.TYPE, "undefined function $name", location), false)

/** The details of an error as OPA writes them: each line after a tab. */
internal fun details(lines: List<String>) = lines.joinToString("\n") { "\t$it" }

/** The location of the error of an expression. */
internal val Expr.errorLocation: Location? get() = location ?: ((kind as? TermExpr)?.term as? Call)?.location

/**
 * [t] as Rego text, as OPA prints a term in an error. A var that the compiler made stands for the term of [subjects] that it
 * replaces, and a local var shows its name without the unique suffix (`x$e0` is `x`).
 */
internal fun text(t: Term, subjects: Map<String, Term>): String = t.text { v ->
    subjects[v.name]?.let { text(it, subjects) } ?: if (v.isWildcard) "_" else v.name.substringBefore('$').ifEmpty { "_" }
}

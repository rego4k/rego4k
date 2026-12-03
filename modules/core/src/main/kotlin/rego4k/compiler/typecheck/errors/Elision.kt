package rego4k.compiler.typecheck.errors

import rego4k.types.AnyType
import rego4k.types.ArrayType
import rego4k.types.FunctionType
import rego4k.types.ObjectType
import rego4k.types.SetType
import rego4k.types.Type
import rego4k.types.keyText
import rego4k.optins.Rego4kVolatile

// The types of a type error with less detail, as OPA writes them in a line that is too long (`check_elide.go` in OPA).

/** The text that stands for the parts of a type that OPA leaves out. */
private const val ELISION = "..."

/** If a line of the details of a type error is longer, OPA elides the types in it. */
private const val MAX_LINE_WIDTH = 80

/** If a type that is not the cause of the error is longer, OPA shows only its outermost kind. */
@Rego4kVolatile const val MAX_ELIDED_TYPE_WIDTH = 32

/** The depth to which OPA compares two types for the difference between them. */
private const val MAX_DIFF_DEPTH = 8

/** [t] as OPA prints a type. An unknown type is `???`. */
@Rego4kVolatile fun sprint(t: Type?): String = t?.toString() ?: "???"

private fun width(s: String) = s.codePointCount(0, s.length)

/** True if a line of [lines] is too long, so that OPA elides the types in the lines. */
@Rego4kVolatile fun tooWide(lines: List<String>) = lines.any { width(it) > MAX_LINE_WIDTH }

/** [t], or only its outermost kind if [t] is long (`elideType` in OPA). */
@Rego4kVolatile fun elideType(t: Type?): String = sprint(t).let { if (width(it) <= MAX_ELIDED_TYPE_WIDTH) it else sprintElided(t, 0) }

/** [t] with the parts more than [depth] levels below it replaced by `...` (`sprintElided` in OPA). */
@Rego4kVolatile fun sprintElided(t: Type?, depth: Int): String = when (t) {
    null -> sprint(t)
    is SetType -> when {
        t.of == null -> t.toString()
        depth == 0 -> "set[$ELISION]"
        else -> "set[${sprintElided(t.of, depth - 1)}]"
    }
    is ArrayType -> composite(
        "array",
        if (depth == 0 && t.static.isNotEmpty()) listOf(ELISION) else t.static.map { sprintElided(it, depth - 1) },
        t.dynamic?.let { if (depth == 0) ELISION else sprintElided(it, depth - 1) },
    )
    is ObjectType -> composite(
        "object",
        if (depth == 0 && t.static.isNotEmpty()) listOf(ELISION) else t.static.map { (k, v) -> "${keyText(k)}: ${sprintElided(v, depth - 1)}" },
        t.dynamic?.let { (k, v) -> if (depth == 0) ELISION else "${sprintElided(k, depth - 1)}: ${sprintElided(v, depth - 1)}" },
    )
    is AnyType -> when {
        t.of.isEmpty() -> t.toString()
        depth == 0 -> any(listOf(ELISION))
        else -> any(t.of.map { sprintElided(it, depth - 1) })
    }
    is FunctionType ->
        if (depth == 0) function(if (t.args.isEmpty()) emptyList() else listOf(ELISION), if (t.result.type == null) sprint(null) else ELISION)
        else function(t.argTypes.map { sprintElided(it, depth - 1) }, sprintElided(t.result.type, depth - 1))
    else -> t.toString()
}

/**
 * [a] and [b] with only the parts that show how they differ (`sprintDiff` in OPA). The parts that are equal on both
 * sides become their outermost kind, and the equal keys of objects and the equal members of unions go away.
 */
@Rego4kVolatile fun sprintDiff(a: Type?, b: Type?): Pair<String, String> = diff(a, b, 0)

private fun diff(a: Type?, b: Type?, depth: Int): Pair<String, String> {
    if (depth >= MAX_DIFF_DEPTH || a == null || b == null || sprint(a) == sprint(b)) return elideType(a) to elideType(b)
    return when {
        a is SetType && b is SetType && a.of != null && b.of != null -> diff(a.of, b.of, depth + 1).let { (l, r) -> "set[$l]" to "set[$r]" }
        a is ArrayType && b is ArrayType -> diffArrays(a, b, depth)
        a is ObjectType && b is ObjectType -> diffObjects(a, b, depth)
        a is AnyType && b is AnyType -> diffAnys(a, b)
        a is FunctionType && b is FunctionType && a.args.size == b.args.size -> diffFunctions(a, b, depth)
        else -> elideType(a) to elideType(b)
    }
}

private fun diffArrays(a: ArrayType, b: ArrayType, depth: Int): Pair<String, String> {
    if (a.static.size != b.static.size || (a.dynamic == null) != (b.dynamic == null)) return sprintElided(a, 1) to sprintElided(b, 1)
    val items = a.static.zip(b.static) { x, y -> diff(x, y, depth + 1) }
    val dynamic = a.dynamic?.let { diff(it, b.dynamic, depth + 1) }
    return composite("array", items.map { it.first }, dynamic?.first) to composite("array", items.map { it.second }, dynamic?.second)
}

private fun diffObjects(a: ObjectType, b: ObjectType, depth: Int): Pair<String, String> {
    val left = mutableListOf<String>()
    val right = mutableListOf<String>()
    var elided = false
    val bKeys = b.static.toMap()
    val aKeys = a.static.toMap()
    // The static keys are sorted on both sides. The keys with equal types do not explain the error, so they go away.
    for ((k, v) in (a.static + b.static.filter { it.first !in aKeys }).sortedBy { it.first }) {
        when {
            k !in bKeys -> left += "${keyText(k)}: ${elideType(v)}"
            k !in aKeys -> right += "${keyText(k)}: ${elideType(v)}"
            sprint(aKeys[k]) == sprint(bKeys[k]) -> elided = true
            else -> diff(aKeys[k], bKeys[k], depth + 1).let { (l, r) -> left += "${keyText(k)}: $l"; right += "${keyText(k)}: $r" }
        }
    }
    val (aDyn, bDyn) = a.dynamic to b.dynamic
    val dynamic = when {
        aDyn != null && bDyn != null -> {
            val (kl, kr) = diff(aDyn.first, bDyn.first, depth + 1)
            val (vl, vr) = diff(aDyn.second, bDyn.second, depth + 1)
            "$kl: $vl" to "$kr: $vr"
        }
        aDyn != null -> "${elideType(aDyn.first)}: ${elideType(aDyn.second)}" to null
        bDyn != null -> null to "${elideType(bDyn.first)}: ${elideType(bDyn.second)}"
        else -> null to null
    }
    return composite("object", withElision(left, elided), dynamic.first) to composite("object", withElision(right, elided), dynamic.second)
}

private fun diffAnys(a: AnyType, b: AnyType): Pair<String, String> {
    // The members of a union have no order for the reader. Thus the members on both sides go away.
    val contains = { any: AnyType, t: Type -> any.of.any { sprint(it) == sprint(t) } }
    val left = a.of.filter { !contains(b, it) }.map(::elideType)
    val right = b.of.filter { !contains(a, it) }.map(::elideType)
    val elided = left.size < a.of.size
    return any(withElision(left, elided)) to any(withElision(right, elided))
}

private fun diffFunctions(a: FunctionType, b: FunctionType, depth: Int): Pair<String, String> {
    val args = a.argTypes.zip(b.argTypes) { x, y -> diff(x, y, depth + 1) }
    val (l, r) = diff(a.result.type, b.result.type, depth + 1)
    return function(args.map { it.first }, l) to function(args.map { it.second }, r)
}

private fun withElision(parts: List<String>, elided: Boolean) = if (elided) parts + ELISION else parts

private fun composite(kind: String, static: List<String>, dynamic: String?) =
    kind + (if (static.isEmpty()) "" else static.joinToString(", ", "<", ">")) + (dynamic?.let { "[$it]" } ?: "")

private fun any(of: List<String>) = if (of.isEmpty()) "any" else of.joinToString(", ", "any<", ">")

private fun function(args: List<String>, result: String) = args.joinToString(", ", "(", ")") + " => " + result

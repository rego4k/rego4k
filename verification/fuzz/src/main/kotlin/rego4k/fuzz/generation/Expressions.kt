package rego4k.fuzz.generation

import rego4k.fuzz.generation.values.quote
import rego4k.types.ArrayType
import rego4k.types.ObjectType
import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.types.keys
import rego4k.types.values
import rego4k.values.Str

// The bodies of a program: the query, the bodies of the rules, and the bodies of comprehensions and `every`.

/** A body of [min] to [max] expressions. The expressions bind vars in [scope]. */
internal fun Generator.body(scope: Scope, min: Int, max: Int): List<Expr> {
    val mark = scope.declarations.size
    val body = List(random.nextInt(min, max + 1)) { expr(scope) }
    return body + used(scope, scope.declarations.drop(mark), render(body))
}

/**
 * Expressions that use each var of [declared] that [text] has only one time: in its declaration.
 * OPA rejects a var that `some` or `every` declares if no other expression uses it.
 */
private fun Generator.used(scope: Scope, declared: List<String>, text: String): List<Expr> =
    declared.filter { Regex("\\b$it\\b").findAll(text).count() < 2 }.map { Expr.Assignment(declare(scope, scope.vars[it]!!), it) }

/**
 * An expression. The values of its `with` modifiers use only the vars that the other expressions bind, because
 * OPA evaluates them before the expression.
 */
private fun Generator.expr(scope: Scope): Expr = when (random.nextInt(20)) {
    in 0..1 -> someIn(scope)
    2 -> every(scope)
    else -> {
        val before = scope.closed()
        val withs = when {
            chance(0.1) -> chain(before)
            chance(0.15) -> List(random.nextInt(1, 4)) { with(before) }
            else -> emptyList()
        }
        simple(scope).withWiths(withs)
    }
}

/** An expression that can have `with` modifiers. */
private fun Generator.simple(scope: Scope): Expr = when (random.nextInt(18)) {
    in 0..4 -> term(scope, valueType(), 2).let { Expr.Assignment(declare(scope, it.type), it.text) }
    5 -> term(scope, valueType(), 2).let { t -> pattern(scope, t.type).let { p -> if (chance(0.5)) Expr.Unification(p, t.text) else Expr.Unification(t.text, p) } }
    6 -> term(scope, Generator.SCALARS.random(random), 1).let { a -> Expr.Unification(a.text, term(scope, a.type, 1).text) }
    in 7..8 -> Expr.Text(comparison(scope))
    9 -> Expr.Text(if (chance(0.25)) print(scope) else membership(scope, withKey = chance(0.3)))
    10 -> Expr.Text(term(scope, ScalarType.BOOLEAN, 1).text)
    in 11..13 -> Expr.Text(callWithOutput(scope))
    14 -> Expr.Text("not " + negatable(scope.closed()))
    else -> Expr.Text((call(scope, ScalarType.BOOLEAN, 1) ?: term(scope, ScalarType.BOOLEAN, 1)).text)
}

/** Two terms of one type and a comparison, for example `x < 2`. */
private fun Generator.comparison(scope: Scope): String {
    val a = term(scope, valueType(), 1)
    return "${a.text} ${listOf("==", "!=", "<", "<=", ">", ">=").random(random)} ${term(scope, a.type, 1).text}"
}

/** `x in xs` or `k, x in xs`: terms and a collection of terms of their types. */
private fun Generator.membership(scope: Scope, withKey: Boolean = false): String {
    val collection = term(scope, collectionType(), 1)
    val key = if (withKey) "${term(scope, keys(collection.type) ?: Type.ANY, 0).text}, " else ""
    return "$key${term(scope, values(collection.type) ?: Type.ANY, 0).text} in ${collection.text}"
}

/** `print` with one or two terms of any type. The OPA server removes `print`, so these cases run in `opa eval`. */
private fun Generator.print(scope: Scope): String = "print(${List(random.nextInt(1, 3)) { term(scope.closed(), Type.ANY, 1).text }.joinToString(", ")})"

/** An expression after `not`. It does not bind vars, because OPA does not permit it. */
private fun Generator.negatable(scope: Scope): String = when (random.nextInt(4)) {
    0 -> comparison(scope)
    1 -> membership(scope)
    2 -> term(scope, ScalarType.BOOLEAN, 1).text
    else -> (call(scope, ScalarType.BOOLEAN, 1) ?: term(scope, ScalarType.BOOLEAN, 1)).text
} + if (chance(0.2)) " with ${with(scope)}" else ""

/**
 * A term that unification can bind to a value of [type]: a new var, or an array or object of new vars if the type
 * has a fixed shape. For example `[x, y] = [1, data.d.a]`.
 */
private fun Generator.pattern(scope: Scope, type: Type): String = when {
    type is ArrayType && type.dynamic == null && type.static.size in 1..3 -> type.static.joinToString(", ", "[", "]") { patternItem(scope, it) }
    type is ObjectType && type.dynamic == null && type.static.size in 1..3 ->
        type.static.joinToString(", ", "{", "}") { (k, t) -> "${quote((k as Str).value)}: ${patternItem(scope, t)}" }
    else -> declare(scope, type)
}

private fun Generator.patternItem(scope: Scope, type: Type?): String = when (random.nextInt(4)) {
    0 -> "_"
    1 -> term(scope.closed(), type ?: Type.ANY, 0).text
    else -> declare(scope, type ?: Type.ANY)
}

/** `some k, v in xs`. A later expression must use the vars, see [used]. */
private fun Generator.someIn(scope: Scope): Expr {
    val domain = term(scope, collectionType(), 1)
    val vars = someVars(scope, domain.type)
    scope.declarations += vars
    return Expr.SomeIn(vars.joinToString(", "), domain.text)
}

private fun Generator.every(scope: Scope): Expr {
    val domain = term(scope.closed(), collectionType(), 1)
    val inner = scope.child()
    val vars = someVars(inner, domain.type).joinToString(", ")
    val body = body(inner, 1, 2)
    return Expr.Text("every $vars in ${domain.text} { ${render(body + used(inner, vars.split(", "), "$vars ${render(body)}"))} }")
}

/** The vars `v` or `k, v` of `some` or `every` over a collection of [type]. */
private fun Generator.someVars(scope: Scope, type: Type): List<String> =
    listOfNotNull(if (chance(0.4)) declare(scope, keys(type) ?: Type.ANY) else null, declare(scope, values(type) ?: Type.ANY))

private fun Generator.collectionType(): Type = when (random.nextInt(4)) {
    0 -> Type.arrayOf(valueType())
    1 -> Type.setOf(valueType())
    2 -> Type.objectOf(ScalarType.STRING, valueType())
    else -> Type.anyOf(Type.arrayOf(Type.ANY), Type.setOf(Type.ANY), Type.objectOf(Type.ANY, Type.ANY))
}

/**
 * Two or three `with` modifiers on paths of one document, for example `with data.d.a.b as 1 with data.d.a as {}`.
 * A later modifier on a path must replace the earlier modifiers on the same path and below it.
 */
private fun Generator.chain(scope: Scope): List<String> {
    val root = listOf("input", "data.d").random(random)
    return List(random.nextInt(2, 4)) { "$root${listOf("", ".a", ".a.b").random(random)} as ${term(scope.closed(), Type.ANY, 1).text}" }
}

/** A `with` modifier. The targets overlap, so that a chain of modifiers can replace the same document two times. */
private fun Generator.with(scope: Scope): String {
    val value = scope.closed()
    val functions = scope.functions
    return when (random.nextInt(if (functions.isEmpty()) 9 else 11)) {
        in 0..3 -> "${listOf("input", "input.a", "input.a.b").random(random)} as ${term(value, Type.ANY, 1).text}"
        in 4..6 -> "${listOf("data.d", "data.d.a", "data.d.a.b").random(random)} as ${term(value, Type.ANY, 1).text}"
        7 -> scope.values.randomOrNull(random)?.let { "data.${it.pkg}.${it.name} as ${term(value, it.type, 1).text}" } ?: "data.d.a as {}"
        8 -> builtins.random(random).let { b ->
            "${b.name} as " + (functions.filter { it.params!!.size == b.args.size }.randomOrNull(random)?.let { "data.${it.pkg}.${it.name}" } ?: constant(b.result).text)
        }
        else -> functions.random(random).let { f ->
            "data.${f.pkg}.${f.name} as " + (functions.firstOrNull { it.params!!.size == f.params!!.size && it != f }?.let { "data.${it.pkg}.${it.name}" }
                ?: constant(f.type).text)
        }
    }
}

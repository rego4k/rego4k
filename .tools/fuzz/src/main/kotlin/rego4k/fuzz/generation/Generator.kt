package rego4k.fuzz.generation

import rego4k.values.Arr
import rego4k.values.Bool
import rego4k.values.Null
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value
import kotlin.random.Random

/**
 * Generates a random [Program] from a grammar of the core language. The same [random] state gives the same program.
 *
 * The grammar prefers the constructs where the compiler must decide the order of the expressions and the safety of
 * the vars: refs with unbound vars in composites, calls with an output argument, `some ... in`, `every`,
 * comprehensions, `not`, chains of `with` modifiers on overlapping paths, `else`, ref heads and functions.
 * The module defines the rules `r0`, `r1`, ... in `package p`. A rule uses only the rules before it, thus there is no recursion.
 * The base data is below `data.d`. It does not overlap the rules.
 */
class Generator(private val random: Random) {
    private enum class Kind { VALUE, BOOLEAN, SET, OBJECT, REF_HEAD, FUNCTION }

    private data class Signature(val name: String, val kind: Kind, val arity: Int)

    /** The vars that a body can use. The generator adds a var when an expression declares it or uses it first. */
    private class Scope(val vars: MutableList<String>, val rules: List<Signature>, val inModule: Boolean) {
        fun child() = Scope(vars.toMutableList(), rules, inModule)
    }

    private val signatures = mutableListOf<Signature>()
    private var vars = 0

    fun program(): Program {
        val data = Obj.of("d" to document(2))
        val input = if (chance(0.8)) document(2) else null
        val rules = (0 until random.nextInt(0, 5)).flatMap { rules("r$it") }
        val scope = Scope(mutableListOf(), signatures.toList(), inModule = false)
        val query = body(scope, 1, 3)
        return Program(rules, query, scope.vars.toList(), input, data)
    }

    // --- Documents --------------------------------------------------------------------------------------

    private fun document(depth: Int): Value = Obj(KEYS.shuffled(random).take(random.nextInt(1, 4)).map { Str(it) to documentValue(depth - 1) })

    private fun documentValue(depth: Int): Value = when (random.nextInt(if (depth > 0) 6 else 4)) {
        0 -> Num(random.nextInt(0, 4))
        1 -> Str(listOf("a", "b", "p", "q").random(random))
        2 -> if (chance(0.8)) Bool(random.nextBoolean()) else Null
        3 -> Arr((0 until random.nextInt(0, 4)).map { Num(random.nextInt(0, 4)) })
        4 -> Arr((0 until random.nextInt(1, 3)).map { documentValue(depth - 1) })
        else -> document(depth)
    }

    // --- Rules --------------------------------------------------------------------------------------------

    /** Returns one or more definitions of the rule [name], and sometimes a default rule. */
    private fun rules(name: String): List<Rule> {
        val kind = Kind.entries.random(random)
        val arity = if (kind == Kind.FUNCTION) random.nextInt(1, 3) else 0
        val definitions = (0 until if (chance(0.3)) 2 else 1).map { definition(name, kind, arity) }
        signatures += Signature(name, kind, arity)
        val default = when {
            kind == Kind.VALUE && chance(0.3) -> Rule("default $name := ${scalar()}", null)
            kind == Kind.FUNCTION && chance(0.2) -> Rule("default $name(${List(arity) { "_" }.joinToString(", ")}) := ${scalar()}", null)
            else -> null
        }
        return definitions + listOfNotNull(default)
    }

    private fun definition(name: String, kind: Kind, arity: Int): Rule {
        val scope = Scope(mutableListOf(), signatures.toList(), inModule = true)
        val params = List(arity) { parameter(scope) }
        val body = body(scope, if (kind == Kind.BOOLEAN) 1 else 0, 2)
        val value = term(scope, 1)
        val head = when (kind) {
            Kind.VALUE -> "$name := $value"
            Kind.BOOLEAN -> name
            Kind.SET -> "$name contains $value"
            Kind.OBJECT -> "$name[${key(scope)}] := $value"
            Kind.REF_HEAD -> name + listOf(".a.b", "[${key(scope)}].c", ".a[${key(scope)}]", ".b").random(random) + " := $value"
            Kind.FUNCTION -> "$name(${params.joinToString(", ")}) := $value"
        }
        val elses = if (kind in setOf(Kind.VALUE, Kind.BOOLEAN, Kind.FUNCTION) && body.isNotEmpty() && chance(0.3))
            (0 until random.nextInt(1, 3)).map { Else(if (kind == Kind.BOOLEAN && chance(0.5)) null else term(scope.child(), 1), body(scope.child(), 1, 2)) }
        else emptyList()
        return Rule(head, body.ifEmpty { null }, elses)
    }

    private fun parameter(scope: Scope): String = when (random.nextInt(6)) {
        0 -> scalar()
        1 -> "[${declare(scope)}, ${declare(scope)}]"
        2 -> "{\"a\": ${declare(scope)}}"
        else -> declare(scope)
    }

    private fun key(scope: Scope): String = if (scope.vars.isNotEmpty() && chance(0.7)) scope.vars.random(random) else scalar()

    // --- Bodies -------------------------------------------------------------------------------------------

    private fun body(scope: Scope, min: Int, max: Int): List<Expr> = (0 until random.nextInt(min, max + 1)).map { expr(scope) }

    private fun expr(scope: Scope): Expr = when (random.nextInt(20)) {
        in 0..1 -> someIn(scope)
        2 -> every(scope)
        3 -> if (chance(0.2)) Expr.Text("some ${declare(scope)}") else simple(scope)
        else -> simple(scope).let { e ->
            when {
                chance(0.1) -> e.withWiths(chain(scope))
                chance(0.15) -> e.withWiths((0 until random.nextInt(1, 4)).map { with(scope) })
                else -> e
            }
        }
    }

    /** An expression that can have `with` modifiers and can be negated. */
    private fun simple(scope: Scope): Expr = when (random.nextInt(17)) {
        in 0..3 -> term(scope, 2).let { Expr.Text("${declare(scope)} := $it") }
        in 4..6 -> pattern(scope).let { p -> term(scope, 2).let { t -> if (chance(0.5)) Expr.Unification(p, t) else Expr.Unification(t, p) } }
        in 7..9 -> Expr.Text("${term(scope, 1)} ${listOf("==", "!=", "<", ">=").random(random)} ${term(scope, 1)}")
        10 -> Expr.Text(ref(scope, 1))
        in 11..12 -> Expr.Text(callWithOutput(scope))
        13 -> Expr.Text("not " + negatable(scope.child()))
        else -> Expr.Text(term(scope, 2))
    }

    /** An expression after `not`. It does not assign vars, because OPA rejects an assignment in a negated expression. */
    private fun negatable(scope: Scope): String = when (random.nextInt(4)) {
        0 -> "${term(scope, 1)} = ${term(scope, 1)}"
        1 -> "${term(scope, 1)} ${listOf("==", "!=", "<").random(random)} ${term(scope, 1)}"
        2 -> ref(scope, 1)
        else -> term(scope, 2)
    } + if (chance(0.2)) " with ${with(scope)}" else ""

    private fun someIn(scope: Scope): Expr {
        val domain = term(scope, 1)
        val value = if (chance(0.2)) pattern(scope) else declare(scope)
        return Expr.Text(if (chance(0.4)) "some ${declare(scope)}, $value in $domain" else "some $value in $domain")
    }

    private fun every(scope: Scope): Expr {
        val domain = term(scope, 1)
        val inner = scope.child()
        val vars = if (chance(0.4)) "${declare(inner)}, ${declare(inner)}" else declare(inner)
        return Expr.Text("every $vars in $domain { ${render(body(inner, 1, 2))} }")
    }

    /**
     * Two or three `with` modifiers on paths of one document, for example `with data.d.a.b as 1 with data.d.a as {}`.
     * A later modifier on a path must replace the earlier modifiers on the same path and below it.
     */
    private fun chain(scope: Scope): List<String> {
        val root = listOf("input", "data.d").random(random)
        return (0 until random.nextInt(2, 4)).map { "$root${listOf("", ".a", ".a.b").random(random)} as ${term(scope, 1)}" }
    }

    /** A `with` modifier. The targets overlap, so that a chain of modifiers can replace the same document two times. */
    private fun with(scope: Scope): String {
        val functions = scope.rules.filter { it.kind == Kind.FUNCTION }
        val values = scope.rules.filter { it.kind != Kind.FUNCTION }
        return when (random.nextInt(if (functions.isEmpty()) 9 else 11)) {
            in 0..3 -> "${listOf("input", "input.a", "input.a.b").random(random)} as ${term(scope, 1)}"
            in 4..6 -> "${listOf("data.d", "data.d.a", "data.d.a.b").random(random)} as ${term(scope, 1)}"
            7 -> if (values.isEmpty()) "data.d.a as {}" else "data.p.${values.random(random).name} as ${term(scope, 1)}"
            8 -> "count as " + (functions.firstOrNull { it.arity == 1 }?.let { "data.p.${it.name}" } ?: scalar())
            9 -> functions.random(random).let { f ->
                "data.p.${f.name} as " + (functions.firstOrNull { it.arity == f.arity && it != f }?.let { "data.p.${it.name}" } ?: scalar())
            }
            else -> "data.p.${functions.random(random).name} as " + (if (chance(0.5)) "count" else scalar())
        }
    }

    // --- Terms --------------------------------------------------------------------------------------------

    private fun term(scope: Scope, depth: Int): String {
        val choice = random.nextInt(if (depth > 0) 20 else 14)
        return when {
            choice < 4 -> scalar()
            choice < 8 -> scope.vars.randomOrNull(random) ?: scalar()
            choice < 14 -> ref(scope, depth)
            choice < 16 -> composite(scope, depth - 1)
            choice < 18 -> call(scope, depth - 1)
            else -> comprehension(scope, depth - 1)
        }
    }

    /** A term that unification can bind: a new var, or a composite with new vars and refs. */
    private fun pattern(scope: Scope): String = when (random.nextInt(5)) {
        0, 1 -> declare(scope)
        2 -> if (chance(0.2)) "_" else declare(scope)
        3 -> "[${(0 until random.nextInt(1, 4)).joinToString(", ") { patternItem(scope) }}]"
        else -> "{\"a\": ${patternItem(scope)}, \"b\": ${patternItem(scope)}}"
    }

    private fun patternItem(scope: Scope): String = when (random.nextInt(4)) {
        0 -> declare(scope)
        1 -> ref(scope, 0)
        2 -> scalar()
        else -> scope.vars.randomOrNull(random) ?: "_"
    }

    private fun ref(scope: Scope, depth: Int): String {
        val values = scope.rules.filter { it.kind != Kind.FUNCTION }
        val head = when (random.nextInt(9)) {
            in 0..2 -> "data.d"
            in 3..4 -> "input"
            in 5..6 -> scope.vars.randomOrNull(random) ?: "data.d"
            else -> values.randomOrNull(random)?.let { if (scope.inModule && chance(0.5)) it.name else "data.p.${it.name}" } ?: "input"
        }
        return head + (0 until random.nextInt(if (head == "data.d" || head == "input") 1 else 0, 3)).joinToString("") { segment(scope, depth) }
    }

    private fun segment(scope: Scope, depth: Int): String = when (random.nextInt(8)) {
        in 0..2 -> "." + KEYS.random(random)
        3 -> "[${random.nextInt(0, 3)}]"
        4 -> "[\"${KEYS.random(random)}\"]"
        5 -> "[${declare(scope)}]"
        6 -> "[${scope.vars.randomOrNull(random) ?: "_"}]"
        else -> if (depth > 0) "[${term(scope, depth - 1)}]" else "[_]"
    }

    private fun composite(scope: Scope, depth: Int): String {
        val items = (0 until random.nextInt(1, 4)).map { term(scope, depth) }
        return when (random.nextInt(3)) {
            0 -> "[${items.joinToString(", ")}]"
            1 -> "{${items.joinToString(", ")}}"
            else -> "{${items.joinToString(", ") { "${if (chance(0.7)) "\"${KEYS.random(random)}\"" else term(scope, 0)}: $it" }}}"
        }
    }

    private fun call(scope: Scope, depth: Int): String {
        val functions = scope.rules.filter { it.kind == Kind.FUNCTION }
        if (functions.isNotEmpty() && chance(0.4)) return functions.random(random).let { f -> "${function(f, scope)}(${args(f.arity, scope, depth)})" }
        return when (random.nextInt(8)) {
            0 -> "${operand(scope, depth)} + ${operand(scope, depth)}"
            1 -> "${operand(scope, depth)} - ${operand(scope, depth)}"
            2 -> "count(${operand(scope, depth)})"
            3 -> "object.get(${operand(scope, depth)}, ${term(scope, depth)}, ${scalar()})"
            4 -> "array.concat(${operand(scope, depth)}, ${operand(scope, depth)})"
            5 -> "sum(${operand(scope, depth)})"
            6 -> "${operand(scope, depth)} | ${operand(scope, depth)}"
            else -> "is_number(${term(scope, depth)})"
        }
    }

    /**
     * An argument of a builtin. It is mostly a var or a ref to the base data or the input, because OPA does not know
     * their types at compile time. A constant of the wrong type makes a type error at compile time,
     * and rego4k has no type checker. Such cases only find the known difference again.
     */
    private fun operand(scope: Scope, depth: Int): String =
        if (chance(0.85)) scope.vars.randomOrNull(random)?.takeIf { chance(0.5) } ?: ref(scope, depth) else term(scope, depth)

    /** A call whose last argument is the output, for example `count(x, n)` or `data.p.r1(1, y)`. */
    private fun callWithOutput(scope: Scope): String {
        val functions = scope.rules.filter { it.kind == Kind.FUNCTION }
        val args = if (functions.isNotEmpty() && chance(0.6)) functions.random(random).let { f -> function(f, scope) to args(f.arity, scope, 1) }
        else listOf("count" to operand(scope, 1), "plus" to "${operand(scope, 1)}, ${operand(scope, 1)}",
            "array.concat" to "${operand(scope, 1)}, ${operand(scope, 1)}").random(random)
        val output = if (chance(0.8)) declare(scope) else term(scope, 0)
        return "${args.first}(${args.second}, $output)"
    }

    private fun function(f: Signature, scope: Scope) = if (scope.inModule && chance(0.5)) f.name else "data.p.${f.name}"

    private fun args(arity: Int, scope: Scope, depth: Int) = (0 until arity).joinToString(", ") { term(scope, depth) }

    private fun comprehension(scope: Scope, depth: Int): String {
        val inner = scope.child()
        val body = render(body(inner, 1, 2))
        return when (random.nextInt(3)) {
            0 -> "[${term(inner, depth)} | $body]"
            1 -> "{${term(inner, depth)} | $body}"
            else -> "{${term(inner, 0)}: ${term(inner, depth)} | $body}"
        }
    }

    private fun scalar() = listOf("0", "1", "2", "3", "\"a\"", "\"b\"", "\"p\"", "true", "false", "null").random(random)

    /** Returns a new var and adds it to [scope]. */
    private fun declare(scope: Scope): String = VARS[vars++ % VARS.size].let { if (vars > VARS.size) "$it${vars / VARS.size}" else it }
        .also { scope.vars += it }

    private fun chance(p: Double) = random.nextDouble() < p

    private companion object {
        val KEYS = listOf("a", "b", "c", "xs")
        val VARS = listOf("x", "y", "z", "k", "v", "i", "j", "w", "u", "s", "t", "n", "m", "e")
    }
}

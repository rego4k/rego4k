package rego4k.fuzz.generation

import rego4k.fuzz.generation.builtins.Arguments
import rego4k.fuzz.generation.builtins.BuiltinSignature
import rego4k.fuzz.generation.values.fits
import rego4k.fuzz.generation.values.quote
import rego4k.types.AnyType
import rego4k.types.ArrayType
import rego4k.types.ObjectType
import rego4k.types.ScalarType
import rego4k.types.SetType
import rego4k.types.Type
import rego4k.types.keys
import rego4k.types.or
import rego4k.types.values
import rego4k.values.Str
import rego4k.values.Value

// The terms of a program. Each function makes a term whose type fits the type that it wants (see `fits`).

/** A term whose type fits [want]. At [depth] 0, the term has no nested terms. */
internal fun Generator.term(scope: Scope, want: Type, depth: Int): Term {
    if (chance(Generator.FAULT)) return fault(want)
    repeat(4) {
        val term = when (random.nextInt(20)) {
            in 0..4 -> constant(want)
            in 5..9 -> variable(scope, want)
            in 10..14 -> ref(scope, want)
            in 15..16 -> if (depth > 0) call(scope, want, depth - 1)?.let { bytesOr(it, want) } else null
            in 17..18 -> if (depth > 0) composite(scope, want, depth - 1) else null
            else -> if (depth > 0) comprehension(scope, want, depth - 1) else null
        }
        if (term != null) return term
    }
    return constant(want)
}

/** A term that breaks a rule on purpose: a var that no expression binds, or a constant of a random type. */
private fun Generator.fault(want: Type): Term = if (chance(0.5)) Term("unbound", want) else constant(Type.ANY).copy(type = want)

/** A constant of a type that fits [want]. A collection has at most two elements of each dynamic type. */
internal fun Generator.constant(want: Type): Term = when (want) {
    is AnyType -> if (want.of.isEmpty() && chance(0.1)) constant(COLLECTIONS.random(random)) else constant(want.of.ifEmpty { Generator.SCALARS }.random(random))
    is ArrayType -> (want.static.map { constant(it ?: Type.ANY) } + few(want.dynamic) { constant(it) })
        .let { items -> Term(items.joinToString(", ", "[", "]") { it.text }, ArrayType(items.map { it.type }, null)) }
    is SetType -> few(want.of) { constant(it) }.let { items ->
        if (items.isEmpty()) Term("set()", want)
        else Term(items.joinToString(", ", "{", "}") { it.text }, SetType(union(items.map { it.type })))
    }
    is ObjectType -> objectTerm(want.static.map { (k, t) -> key(k) to constant(t ?: Type.ANY) } +
        few(want.dynamic) { (k, v) -> constant(k ?: ScalarType.STRING) to constant(v ?: Type.ANY) }.distinctBy { it.first.text })
    else -> Term(literal(want), want)
}

/**
 * Zero to two items of [type], or none if [type] is null. Mostly one or two, because the type checker of OPA gives
 * a match error for some uses of an empty collection, for example `some x in {}`.
 */
private fun <T : Any, R> Generator.few(type: T?, item: (T) -> R): List<R> =
    if (type == null || chance(0.1)) emptyList() else List(random.nextInt(1, 3)) { item(type) }

/** The key of a static member of an object type. The generator makes only string keys in a static object type. */
private fun key(k: Value) = Term(quote((k as Str).value), ScalarType.STRING)

/** An object of the [members]. Its type has a dynamic key type and value type, because a key can be a var. */
private fun objectTerm(members: List<Pair<Term, Term>>) = Term(
    members.joinToString(", ", "{", "}") { (k, v) -> "${k.text}: ${v.text}" },
    ObjectType(emptyList(), if (members.isEmpty()) null else union(members.map { it.first.type }) to union(members.map { it.second.type })),
)

/** The union of [types], or null (unknown) if there are none. */
private fun union(types: List<Type>): Type? = types.fold(null as Type?) { t, x -> or(t, x) }

/** A bound var whose type fits [want], or null if the scope has none. */
private fun Generator.variable(scope: Scope, want: Type): Term? =
    scope.vars.entries.filter { fits(want, it.value) }.randomOrNull(random)?.let { (name, type) -> Term(name, type) }

/**
 * A ref that selects a value whose type fits [want]. It starts at a document, at a bound var, or at a rule, and has at
 * most two more segments. A segment can be a new var, for example `data.d.a[i]`. Then the ref binds the var.
 */
internal fun Generator.ref(scope: Scope, want: Type): Term? {
    val starts = roots.map { (text, doc) -> Term(text, doc.type) } +
        scope.vars.map { (name, type) -> Term(name, type) }.filter { it.type !is AnyType } +
        scope.values.map { Term(ruleRef(scope, it), it.type) }
    val (start, selection) = starts.shuffled(random).firstNotNullOfOrNull { start ->
        selections(start.type, 2).filter { (path, type) -> fits(want, type) && (scope.canBind || path.none { it is Segment.Iteration }) }
            .randomOrNull(random)?.let { start to it }
    } ?: return null
    val (path, type) = selection
    return Term(start.text + path.joinToString("") { it.render(this, scope) }, type)
}

/** A segment of a ref: a constant key, or a key that iterates over all the keys of a collection. */
private sealed interface Segment {
    fun render(generator: Generator, scope: Scope): String

    data class Key(val text: String) : Segment {
        override fun render(generator: Generator, scope: Scope) = text
    }

    /** A new var of type [key], or `_`. */
    data class Iteration(val key: Type) : Segment {
        override fun render(generator: Generator, scope: Scope) = if (generator.chance(0.7)) "[${generator.declare(scope, key)}]" else "[_]"
    }
}

/** The paths of at most [levels] segments into a value of [type], with the type of the value that each path selects. */
private fun selections(type: Type?, levels: Int): List<Pair<List<Segment>, Type>> {
    if (type == null) return emptyList()
    val here = listOf(emptyList<Segment>() to type)
    if (levels == 0) return here
    val steps: List<Pair<Segment, Type?>> = when (type) {
        is ObjectType -> type.static.map { (k, t) -> Segment.Key((k as Str).value.let { if (IDENTIFIER.matches(it)) ".$it" else "[${quote(it)}]" }) to t } +
            listOfNotNull(type.dynamic?.let { (k, v) -> Segment.Iteration(k ?: Type.ANY) to v }) +
            listOfNotNull(values(type)?.takeIf { type.static.isNotEmpty() }?.let { Segment.Iteration(keys(type) ?: ScalarType.STRING) to it })
        is ArrayType -> type.static.mapIndexed { i, t -> Segment.Key("[$i]") to t } +
            listOfNotNull(values(type)?.let { Segment.Iteration(ScalarType.NUMBER) to it })
        is SetType -> listOfNotNull(type.of?.let { Segment.Iteration(it) to it })
        else -> emptyList()
    }
    return here + steps.flatMap { (segment, t) -> selections(t, levels - 1).map { (path, selected) -> listOf(segment) + path to selected } }
}

private val IDENTIFIER = Regex("[a-z][a-z0-9_]*")

/**
 * The ref to [rule] from [scope]: its name in the same package, the name of an import and its name, or the full ref
 * `data.<pkg>.<name>`.
 */
internal fun Generator.ruleRef(scope: Scope, rule: RuleSignature): String {
    val import = imports[scope.pkg]?.get(rule.pkg)
    return when {
        scope.pkg == rule.pkg && chance(0.5) -> rule.name
        import != null && chance(0.6) -> "$import.${rule.name}"
        else -> "data.${rule.pkg}.${rule.name}"
    }
}

/** A call of a builtin or of a function whose result fits [want], or null if there is none. */
internal fun Generator.call(scope: Scope, want: Type, depth: Int): Term? {
    val fitting = builtins.filter { fits(want, it.result) }
    val functions = scope.functions.filter { fits(want, it.type) }
    if (functions.isNotEmpty() && (fitting.isEmpty() || chance(0.4))) {
        val f = functions.random(random)
        return Term("${ruleRef(scope, f)}(${f.params!!.joinToString(", ") { term(scope, it, depth).text }})", f.type)
    }
    val b = fitting.randomOrNull(random) ?: return null
    val args = arguments(scope, b, depth)
    val operator = OPERATORS[b.name]?.takeIf { chance(0.7) }
    return Term(if (operator != null) "(${args[0]} $operator ${args[1]})" else "${b.name}(${args.joinToString(", ")})", b.result)
}

/** The arguments of a call of [builtin]: a good argument of [Arguments] or a random term of the type of the argument. */
private fun Generator.arguments(scope: Scope, builtin: BuiltinSignature, depth: Int): List<String> =
    builtin.args.mapIndexed { i, type ->
        val good = arguments[builtin.name, i]
        if (good.isNotEmpty() && (arguments.required(builtin.name, i) || chance(0.5))) good.random(random) else term(scope, type, depth).text
    }

/** A call with its result in a new var, for example `count(x, n)`. */
internal fun Generator.callWithOutput(scope: Scope): String {
    val functions = scope.functions
    if (functions.isNotEmpty() && chance(0.5)) {
        val f = functions.random(random)
        return "${ruleRef(scope, f)}(${f.params!!.joinToString("") { term(scope, it, 1).text + ", " }}${declare(scope, f.type)})"
    }
    val b = builtins.random(random)
    return "${b.name}(${arguments(scope, b, 1).joinToString("") { "$it, " }}${declare(scope, b.result)})"
}

/** An array, set or object of terms, whose type fits [want], or null if [want] is not a collection. */
private fun Generator.composite(scope: Scope, want: Type, depth: Int): Term? = when (want) {
    is AnyType -> want.of.ifEmpty { COLLECTIONS }.filter { it is ArrayType || it is SetType || it is ObjectType }.randomOrNull(random)
        ?.let { composite(scope, it, depth) }
    is ArrayType -> (want.static.map { term(scope, it ?: Type.ANY, depth) } + few(want.dynamic) { term(scope, it, depth) })
        .let { items -> Term(items.joinToString(", ", "[", "]") { it.text }, ArrayType(items.map { it.type }, null)) }
    is SetType -> List(random.nextInt(1, 3)) { term(scope, want.of ?: Type.ANY, depth) }
        .let { items -> Term(items.joinToString(", ", "{", "}") { it.text }, SetType(union(items.map { it.type }))) }
    is ObjectType -> objectTerm(want.static.map { (k, t) -> key(k) to term(scope, t ?: Type.ANY, depth) } +
        few(want.dynamic) { (k, v) -> term(scope.closed(), k ?: ScalarType.STRING, 0) to term(scope, v ?: Type.ANY, depth) })
    ScalarType.STRING -> template(scope, depth)
    else -> null
}

/** A template string with terms of any type, for example `$"a{x}b{[1, y]}"`. A `{` of the text has the escape `\{`. */
private fun Generator.template(scope: Scope, depth: Int): Term {
    val parts = List(random.nextInt(1, 4)) {
        if (chance(0.5)) "{${term(scope.closed(), Type.ANY, depth).text}}" else quote(literals.string().value).drop(1).dropLast(1).replace("{", "\\{")
    }
    return Term("\$\"${parts.joinToString("")}\"", ScalarType.STRING)
}

/** An array, set or object comprehension whose type fits [want], or null if [want] is not a collection. */
private fun Generator.comprehension(scope: Scope, want: Type, depth: Int): Term? {
    val kind = when (want) {
        is AnyType -> if (want.of.isEmpty()) COLLECTIONS.random(random) else return null
        is ArrayType, is SetType, is ObjectType -> want
        else -> return null
    }
    if (chance(0.3)) union(scope, kind, depth)?.let { return it }
    val inner = scope.child()
    val body = render(body(inner, 1, 2))
    val head = inner.closed()
    return when (kind) {
        is ArrayType -> term(head, values(kind) ?: Type.ANY, depth).let { Term("[${it.text} | $body]", Type.arrayOf(it.type)) }
        is SetType -> term(head, kind.of ?: Type.ANY, depth).let { Term("{${it.text} | $body}", Type.setOf(it.type)) }
        else -> {
            val k = term(head, keys(kind) ?: ScalarType.STRING, 0)
            val v = term(head, values(kind) ?: Type.ANY, depth)
            Term("{${k.text}: ${v.text} | $body}", Type.objectOf(k.type, v.type))
        }
    }
}

/**
 * A collection of the [kind] of a comprehension, whose element looks like the head of a comprehension with an operator,
 * for example `[x & y | z]` or `{"a": n + 1 == y | z}`. OPA reads the head of a comprehension as a term without
 * operators. Thus after an operator, the brackets or braces hold a collection, and `|` is a set union.
 * The element is one of these:
 * - a set operation and a union: `a & b | c` or `a - b | c`, with sets `a`, `b` and `c`. `a | b | c` is not a collection:
 *   it is a comprehension with the head `a` and the body `b | c`.
 * - a comparison with a union: `a == b | c`, with sets `b` and `c`. `a` is a set or an arithmetic operation, for example `n + 1`.
 * Returns null if the element type of [kind] cannot be a set or a boolean.
 */
private fun Generator.union(scope: Scope, kind: Type, depth: Int): Term? {
    val want = (if (kind is SetType) kind.of else values(kind)) ?: Type.ANY
    val sets = if (want is SetType) want else Type.setOf(Type.ANY)
    val (element, type) = when {
        fits(want, sets) && chance(0.5) -> {
            val (a, b, c) = List(3) { term(scope, sets, depth).text }
            "$a ${listOf("&", "|", "-").random(random)} $b | $c" to sets
        }
        fits(want, ScalarType.BOOLEAN) -> {
            val a = if (chance(0.5)) term(scope, sets, depth).text
            else "${term(scope, ScalarType.NUMBER, depth).text} ${listOf("+", "-", "*", "/", "%").random(random)} ${term(scope, ScalarType.NUMBER, depth).text}"
            "$a ${listOf("==", "!=", "<", "<=", ">", ">=").random(random)} ${term(scope, sets, depth).text} | ${term(scope, sets, depth).text}" to ScalarType.BOOLEAN
        }
        else -> return null
    }
    return when (kind) {
        is ArrayType -> Term("[$element]", ArrayType(listOf(type), null))
        is SetType -> Term("{$element}", Type.setOf(type))
        else -> objectTerm(listOf(term(scope.closed(), keys(kind) ?: ScalarType.STRING, 0) to Term(element, type)))
    }
}

/**
 * [call], or with a probability of 10%, if a string fits [want], a string of 1 to 3 random bytes that are often not
 * UTF-8, for example `hex.decode("ff41")`. A Go string can hold any bytes, and the builtins of OPA keep them or read
 * them. The choice uses [Generator.bytesRandom], so the other terms of the program do not change.
 */
private fun Generator.bytesOr(call: Term, want: Type): Term {
    if (!fits(want, ScalarType.STRING) || bytesRandom.nextDouble() >= 0.1) return call
    return Term("hex.decode(\"${List(bytesRandom.nextInt(1, 4)) { BYTES.random(bytesRandom) }.joinToString("")}\")", ScalarType.STRING)
}

/** The bytes of [bytesOr]: ASCII, bytes that start or continue a UTF-8 sequence, and bytes that are never UTF-8. */
private val BYTES = listOf("00", "20", "41", "61", "80", "a0", "ac", "c3", "e2", "82", "ed", "f0", "9f", "fe", "ff")

private val COLLECTIONS = listOf(Type.arrayOf(Type.ANY), Type.setOf(Type.ANY), Type.objectOf(ScalarType.STRING, Type.ANY), Type.objectOf(Type.ANY, Type.ANY))

/** The builtins that have an operator. A call of them is often the operator between the two arguments, for example `(a + b)`. */
private val OPERATORS = mapOf("plus" to "+", "minus" to "-", "mul" to "*", "div" to "/", "rem" to "%", "and" to "&", "or" to "|",
    "equal" to "==", "neq" to "!=", "lt" to "<", "lte" to "<=", "gt" to ">", "gte" to ">=")

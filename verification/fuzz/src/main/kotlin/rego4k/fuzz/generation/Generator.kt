package rego4k.fuzz.generation

import rego4k.fuzz.generation.builtins.Arguments
import rego4k.fuzz.generation.builtins.BuiltinSignature
import rego4k.fuzz.generation.values.Document
import rego4k.fuzz.generation.values.Literals
import rego4k.types.ObjectType
import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.values.Str
import kotlin.random.Random

/**
 * Generates a random [Program]. The same [random] state gives the same program.
 *
 * The generator knows the type of each term and the vars that each body binds. Thus most programs pass the
 * compiler of OPA: a term uses only bound vars, and the argument of a builtin has the type that the builtin declares.
 * The calls use the [builtins] of OPA (see `builtins/Capabilities.kt`), with good [arguments] for some of them.
 * With the small probability [FAULT], a term breaks these rules on purpose, so that some programs have a compile error.
 *
 * The grammar prefers the constructs where the compiler must decide the order of the expressions and the safety of
 * the vars: refs with vars in composites, calls with an output argument, `some ... in`, `every`, comprehensions,
 * `not`, chains of `with` modifiers on overlapping paths, `else`, ref heads and functions.
 * The rules `r0`, `r1`, ... are in the [PACKAGES]. The module of a package imports some other packages, with or
 * without an alias. A rule uses only the rules before it, thus there is no recursion.
 * The base data is below `data.d` and `data.p.base`: the main package has both rules and base data.
 * The input is mostly an object, but it can also be absent, `null`, an array or a scalar.
 *
 * `Expressions.kt` makes the bodies, and `Terms.kt` makes the terms.
 */
class Generator(
    internal val random: Random,
    internal val builtins: List<BuiltinSignature>,
    internal val arguments: Arguments,
    /** The random source of the strings of bytes (`bytesOr` in `Terms.kt`). It is separate, so that they do not change the other terms. */
    internal val bytesRandom: Random,
) {
    internal val literals = Literals(random)

    /** The documents that a ref can start at, for example `data.d` and `input`. */
    internal var roots: List<Pair<String, Document>> = emptyList()

    /** For each package, the packages that its module imports, with the name of each import. */
    internal var imports: Map<String, Map<String, String>> = emptyMap()

    private val signatures = mutableListOf<RuleSignature>()
    private var vars = 0

    fun program(): Program {
        val data = Document.obj(random, literals, 2)
        val base = Document.obj(random, literals, 1)
        val input = when (random.nextInt(20)) {
            in 0..13 -> Document.obj(random, literals, 2)
            in 14..15 -> null
            16 -> Document("null", ScalarType.NULL)
            else -> Document.value(random, literals, 2)
        }
        roots = listOfNotNull("data.d" to data, "data.${Program.PACKAGE}.base" to base, input?.let { "input" to it })
        imports = PACKAGES.associateWith { pkg -> PACKAGES.filter { it != pkg && chance(0.5) }.associateWith { it.substringAfterLast('.').let { last -> if (chance(0.5)) last else "l_$last" } } }
        val rules = (0 until random.nextInt(0, 6)).map { n -> PACKAGES[if (chance(0.5)) 0 else random.nextInt(PACKAGES.size)].let { it to rules(it, "r$n") } }
        val scope = Scope(mutableMapOf(), signatures.toList(), pkg = null)
        val query = body(scope, 1, 3)
        val modules = PACKAGES.map { pkg ->
            Module(pkg, imports.getValue(pkg).map { (target, name) -> "data.$target" + if (name == target.substringAfterLast('.')) "" else " as $name" },
                rules.filter { it.first == pkg }.flatMap { it.second })
        }
        return Program(modules, query, scope.vars.keys.toList(), input?.json, "{\"d\":${data.json},\"${Program.PACKAGE}\":{\"base\":${base.json}}}")
    }

    // --- Rules --------------------------------------------------------------------------------------------

    private enum class Kind { VALUE, BOOLEAN, SET, OBJECT, REF_HEAD, FUNCTION }

    /** Returns one or more definitions of the rule [name] in the package [pkg], and sometimes a default rule. */
    private fun rules(pkg: String, name: String): List<Rule> {
        val kind = Kind.entries.random(random)
        val type = if (kind == Kind.BOOLEAN) ScalarType.BOOLEAN else valueType()
        val params = if (kind == Kind.FUNCTION) List(random.nextInt(1, 3)) { valueType() } else null
        val refHead = REF_HEADS.random(random)
        val definitions = (0 until if (chance(0.3)) 2 else 1).map { definition(pkg, name, kind, type, params, refHead.first) }
        signatures += RuleSignature(pkg, name, refType(kind, type, refHead.second), params)
        val default = when {
            kind in setOf(Kind.VALUE, Kind.BOOLEAN) && chance(0.3) -> Rule("default $name := ${constant(type).text}", null)
            kind == Kind.FUNCTION && chance(0.2) -> Rule("default $name(${params!!.joinToString(", ") { "_" }}) := ${constant(type).text}", null)
            else -> null
        }
        return definitions + listOfNotNull(default)
    }

    private fun definition(pkg: String, name: String, kind: Kind, type: Type, params: List<Type>?, refHead: String): Rule {
        val parameters = Scope(mutableMapOf(), signatures.toList(), pkg)
        val args = params?.map { parameter(parameters, it) }
        val scope = parameters.child()
        val body = body(scope, if (kind == Kind.BOOLEAN) 1 else 0, 2)
        val head = scope.closed()
        val value = term(head, type, 1).text
        val text = when (kind) {
            Kind.VALUE -> "$name := $value"
            Kind.BOOLEAN -> name
            Kind.SET -> "$name contains $value"
            Kind.OBJECT -> "$name[${term(head, ScalarType.STRING, 0).text}] := $value"
            Kind.REF_HEAD -> name + refHead.replace("K", term(head, ScalarType.STRING, 0).text) + " := $value"
            Kind.FUNCTION -> "$name(${args!!.joinToString(", ")}) := $value"
        }
        val elses = if (kind in setOf(Kind.VALUE, Kind.BOOLEAN, Kind.FUNCTION) && body.isNotEmpty() && chance(0.3))
            List(random.nextInt(1, 3)) {
                val inner = parameters.child()
                val elseBody = body(inner, 1, 2)
                Else(if (kind == Kind.BOOLEAN && chance(0.5)) null else term(inner.closed(), type, 1).text, elseBody)
            }
        else emptyList()
        return Rule(text, body.ifEmpty { null }, elses)
    }

    /** The type of the ref to a rule of [kind] with values of [type]. A ref head rule makes an object of type [refHead]. */
    private fun refType(kind: Kind, type: Type, refHead: (Type) -> Type): Type = when (kind) {
        Kind.SET -> Type.setOf(type)
        Kind.OBJECT -> Type.objectOf(ScalarType.STRING, type)
        Kind.REF_HEAD -> refHead(type)
        else -> type
    }

    /** A parameter of a function: mostly a new var, sometimes a constant that the argument must match. */
    private fun parameter(scope: Scope, type: Type): String =
        if (chance(0.2) && type in SCALARS) literal(type) else declare(scope, type)

    /** A type for the value of a rule or of a var. */
    internal fun valueType(): Type = VALUE_TYPES.random(random)

    /** A scalar of [type]. */
    internal fun literal(type: Type): String = literals.of(type).rego

    /** Returns a new var of [type] and adds it to [scope]. */
    internal fun declare(scope: Scope, type: Type): String {
        val name = VARS[vars % VARS.size] + if (vars >= VARS.size) "${vars / VARS.size}" else ""
        vars++
        scope.vars[name] = type
        return name
    }

    internal fun chance(p: Double) = random.nextDouble() < p

    internal companion object {
        /** The probability that a term breaks the rules of safety or of types on purpose. */
        const val FAULT = 0.002

        /** The packages of the rules. The first one is the main package. */
        val PACKAGES = listOf(Program.PACKAGE, "lib.util", "lib.helpers")

        val SCALARS = listOf(ScalarType.NUMBER, ScalarType.STRING, ScalarType.BOOLEAN, ScalarType.NULL)

        val VALUE_TYPES = SCALARS + listOf(ScalarType.NUMBER, ScalarType.STRING, Type.arrayOf(ScalarType.NUMBER), Type.arrayOf(ScalarType.STRING),
            Type.setOf(ScalarType.STRING), Type.objectOf(ScalarType.STRING, ScalarType.NUMBER), Type.ANY)

        val VARS = listOf("x", "y", "z", "k", "v", "i", "j", "n", "m", "e", "s", "t")

        /** The forms of a ref head. `K` is a key. Each form has the type of the object that it makes. */
        val REF_HEADS: List<Pair<String, (Type) -> Type>> = listOf(
            ".a.b" to { t -> ObjectType(listOf(Str("a") to ObjectType(listOf(Str("b") to t), null)), null) },
            "[K].c" to { t -> Type.objectOf(ScalarType.STRING, ObjectType(listOf(Str("c") to t), null)) },
            ".a[K]" to { t -> ObjectType(listOf(Str("a") to Type.objectOf(ScalarType.STRING, t)), null) },
            ".b" to { t -> ObjectType(listOf(Str("b") to t), null) },
        )
    }
}

package rego4k

import org.http4k.format.Json
import org.http4k.format.JsonType
import rego4k.ast.Module
import rego4k.compile.CompiledPolicy
import rego4k.compile.CompiledQuery
import rego4k.compile.Compiler
import rego4k.eval.Evaluator
import rego4k.parse.RegoParser

/**
 * Entry point. Rego is parameterised by an http4k [Json] implementation, so documents can be passed
 * in and out as Jackson, Gson, Moshi, ... nodes.
 *
 * The engine has no builtins of its own: every function a policy calls, including operators such as `==` and
 * `+`, is one registered here. OPA's standard library is one such set (`StandardBuiltins.all`, in the
 * `rego4k-builtins` module), and your own are registered the same way, alongside or instead of it.
 *
 * ```
 * val rego = Rego(Jackson) {
 *     builtins(StandardBuiltins.all)
 *     builtin("hello", 1) { args -> Str("hello ${args.str(0)}") }
 * }
 * val policy = rego.compile(mapOf("policy.rego" to source))
 * val results = policy.query("data.example.allow", input = Jackson.parse("""{"user": "bob"}"""))
 * ```
 */
class Rego<NODE>(private val json: Json<NODE>, configure: Config.() -> Unit = {}) {

    class Config internal constructor() {
        internal val builtins = LinkedHashMap<String, Builtin>()
        /** Registers [b], replacing any builtin already registered with its name. */
        fun builtin(b: Builtin) { builtins[b.name] = b }
        fun builtins(bs: Iterable<Builtin>) = bs.forEach { builtin(it) }
        fun builtin(name: String, arity: Int, fn: BuiltinContext.(List<Value>) -> Value?) = builtin(Builtin(name, arity, fn))
    }

    private val engine = RegoEngine(Config().apply(configure).builtins.values.toList())

    fun compile(modules: Map<String, String>): Policy<NODE> = Policy(json, engine.compile(modules))
    fun compile(vararg modules: String): Policy<NODE> =
        compile(modules.mapIndexed { i, m -> "module$i.rego" to m }.toMap())

    class Policy<NODE> internal constructor(private val json: Json<NODE>, private val compiled: RegoEngine.Compiled) {
        /** Runs [query], returning one map of variable bindings per solution. */
        fun query(query: String, input: NODE? = null, data: NODE? = null, strictBuiltinErrors: Boolean = false): List<Map<String, NODE>> =
            compiled.query(query, input?.let { toValue(json, it) }, data?.let { toValue(json, it) } ?: Obj.EMPTY, strictBuiltinErrors)
                .map { row -> row.mapValues { fromValue(json, it.value) } }

        /** Evaluates [query] and returns the value of its single expression, or null if undefined. */
        fun eval(query: String, input: NODE? = null, data: NODE? = null): NODE? =
            query("__result__ = ($query)", input, data).firstOrNull()?.get("__result__")
    }

    companion object {
        /** Formats a value as Rego source text, e.g. `{"a": [1, 2], "b": {true}}`. */
        fun format(v: Value): String = buildString { fmt(v, this) }

        private fun fmt(v: Value, sb: StringBuilder) {
            when (v) {
                is Null -> sb.append("null")
                is Bool -> sb.append(v.value)
                is Num -> sb.append(Num.format(v.value))
                is Str -> quote(v.value, sb)
                is Arr -> { sb.append('['); v.items.forEachIndexed { i, x -> if (i > 0) sb.append(", "); fmt(x, sb) }; sb.append(']') }
                is SetV -> if (v.isEmpty()) sb.append("set()") else {
                    sb.append('{'); v.forEachIndexed { i, x -> if (i > 0) sb.append(", "); fmt(x, sb) }; sb.append('}')
                }
                is Obj -> {
                    sb.append('{')
                    v.entries.forEachIndexed { i, e -> if (i > 0) sb.append(", "); fmt(e.key, sb); sb.append(": "); fmt(e.value, sb) }
                    sb.append('}')
                }
            }
        }

        fun quote(s: String, sb: StringBuilder = StringBuilder()): StringBuilder {
            sb.append('"')
            for (c in s) when (c) {
                '"' -> sb.append("\\\""); '\\' -> sb.append("\\\\"); '\n' -> sb.append("\\n"); '\r' -> sb.append("\\r"); '\t' -> sb.append("\\t")
                else -> if (c < ' ') sb.append(String.format("\\u%04x", c.code)) else sb.append(c)
            }
            return sb.append('"')
        }

        fun <NODE> toValue(json: Json<NODE>, node: NODE): Value = when (json.typeOf(node)) {
            JsonType.Object -> Obj(json.fields(node).map { (k, v) -> Str(k) to toValue(json, v) })
            JsonType.Array -> Arr(json.elements(node).map { toValue(json, it) })
            JsonType.String -> Str(rego4k.encoding.JsonReader.sanitize(json.text(node)))
            JsonType.Integer, JsonType.Number -> Num(json.decimal(node))
            JsonType.Boolean -> Bool(json.bool(node))
            JsonType.Null -> Null
        }

        /** Compact JSON text, as Go's encoding/json writes it (sets become arrays). */
        fun toJson(v: Value): String = rego4k.encoding.JsonWriter.write(v).toString()

        /** Converts to JSON: sets become arrays, non-string object keys become their compact JSON text. */
        fun <NODE> fromValue(json: Json<NODE>, v: Value): NODE = when (v) {
            is Null -> json.nullNode()
            is Bool -> json.boolean(v.value)
            is Num -> if (v.isInteger) json.number(v.value.toBigIntegerExact()) else json.number(v.value)
            is Str -> json.string(v.value)
            is Arr -> json.array(v.items.map { fromValue(json, it) })
            is SetV -> json.array(v.map { fromValue(json, it) })
            is Obj -> json.obj(v.entries.map { (k, x) -> (if (k is Str) k.value else toJson(k)) to fromValue(json, x) })
        }
    }
}

/** The JSON-independent engine: parses, compiles and evaluates using [Value]s, calling only the given [builtins]. */
class RegoEngine(builtins: List<Builtin> = emptyList()) {
    /** By name; a later builtin with the same name replaces an earlier one. */
    val builtins: Map<String, Builtin> = builtins.associateBy { it.name }

    private fun arity(name: String): Int? = builtins[name]?.arity ?: if (name == "print") -1 else null

    fun compile(modules: Map<String, String>): Compiled =
        compileModules(modules.map { (file, src) -> RegoParser.parseModule(src, file) })

    fun compileModules(modules: List<Module>): Compiled = Compiled(Compiler(::arity).compile(modules))

    inner class Compiled internal constructor(val policy: CompiledPolicy) {
        fun query(query: String, input: Value?, data: Value = Obj.EMPTY, strict: Boolean = false, context: BuiltinContext = BuiltinContext()): List<Map<String, Value>> =
            prepare(query).eval(input, data, strict, context)

        /** Parses and compiles [query] once, for repeated evaluation (like OPA's PrepareForEval). */
        fun prepare(query: String): Prepared = Prepared(Compiler(::arity).compileQuery(RegoParser.parseQuery(query)))

        inner class Prepared internal constructor(private val compiled: CompiledQuery) {
            fun eval(input: Value?, data: Value = Obj.EMPTY, strict: Boolean = false, context: BuiltinContext = BuiltinContext()): List<Map<String, Value>> =
                Evaluator(policy, builtins, data).query(compiled, input, strict, context)
        }
    }

    /** Evaluates a constant term, e.g. an `input_term`. */
    fun evalTerm(source: String): Value? =
        compileModules(emptyList()).query("__x__ = ($source)", null).firstOrNull()?.get("__x__")
}

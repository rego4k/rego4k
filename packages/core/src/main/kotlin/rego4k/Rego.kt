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
 * The entry point. Rego takes an http4k [Json] implementation as a parameter.
 * Thus documents (input, data and results) go in and come out as Jackson, Gson, Moshi or other nodes.
 * Rego converts each node to a [Value] and back, with [toValue] and [fromValue]. It does not read or write JSON text.
 * The JSON text that policies read and write (for example `json.unmarshal`) is the job of
 * [rego4k.encoding.JsonReader] and [rego4k.encoding.JsonWriter], which give the same results as OPA.
 *
 * The engine has no builtins of its own. Each function that a policy calls is a builtin that you register here.
 * This includes operators such as `==` and `+`.
 * The OPA standard library is one set of builtins (`StandardBuiltins.all`, in the `rego4k-builtins` module).
 * Register your own builtins in the same way. You can use them together with the standard library or in its place.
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
        /** Registers [b]. If a builtin with the same name is already registered, [b] replaces it. */
        fun builtin(b: Builtin) { builtins[b.name] = b }
        fun builtins(bs: Iterable<Builtin>) = bs.forEach { builtin(it) }
        fun builtin(name: String, arity: Int, fn: BuiltinContext.(List<Value>) -> Value?) = builtin(Builtin(name, arity, fn))
    }

    private val engine = RegoEngine(Config().apply(configure).builtins.values.toList())

    fun compile(modules: Map<String, String>): Policy<NODE> = Policy(json, engine.compile(modules))

    class Policy<NODE> internal constructor(private val json: Json<NODE>, private val compiled: RegoEngine.Compiled) {
        /** Runs [query]. Returns one map of variable bindings for each solution. */
        fun query(query: String, input: NODE? = null, data: NODE? = null, strictBuiltinErrors: Boolean = false): List<Map<String, NODE>> =
            compiled.query(query, input?.let { toValue(json, it) }, data?.let { toValue(json, it) } ?: Obj.EMPTY, strictBuiltinErrors)
                .map { row -> row.mapValues { fromValue(json, it.value) } }

        /** Evaluates [query] and returns the value of its single expression. If the value is undefined, returns null. */
        fun eval(query: String, input: NODE? = null, data: NODE? = null): NODE? =
            query("__result__ = ($query)", input, data).firstOrNull()?.get("__result__")
    }

    companion object {
        /** Formats a value as Rego source text, for example `{"a": [1, 2], "b": {true}}`. */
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

        /** Returns compact JSON text, as Go's `encoding/json` writes it. Sets become arrays. */
        fun toJson(v: Value): String = rego4k.encoding.JsonWriter.write(v).toString()

        /** Converts to JSON. Sets become arrays. An object key that is not a string becomes its compact JSON text. */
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

/** The engine without a JSON library. It parses, compiles and evaluates with [Value]s. It calls only the given [builtins]. */
class RegoEngine(builtins: List<Builtin> = emptyList()) {
    /** The builtins by name. If two builtins have the same name, the later builtin replaces the earlier builtin. */
    val builtins: Map<String, Builtin> = builtins.associateBy { it.name }

    private fun arity(name: String): Int? = builtins[name]?.arity ?: if (name == "print") -1 else null

    fun compile(modules: Map<String, String>): Compiled =
        compileModules(modules.map { (file, src) -> RegoParser.parseModule(src, file) })

    fun compileModules(modules: List<Module>): Compiled = Compiled(Compiler(::arity).compile(modules))

    inner class Compiled internal constructor(val policy: CompiledPolicy) {
        fun query(query: String, input: Value?, data: Value = Obj.EMPTY, strict: Boolean = false, context: BuiltinContext = BuiltinContext()): List<Map<String, Value>> =
            prepare(query).eval(input, data, strict, context)

        /** Parses and compiles [query] one time, for repeated evaluation. This is like `PrepareForEval` in OPA. */
        fun prepare(query: String): Prepared = Prepared(Compiler(::arity).compileQuery(RegoParser.parseQuery(query)))

        inner class Prepared internal constructor(private val compiled: CompiledQuery) {
            fun eval(input: Value?, data: Value = Obj.EMPTY, strict: Boolean = false, context: BuiltinContext = BuiltinContext()): List<Map<String, Value>> =
                Evaluator(policy, builtins, data).query(compiled, input, strict, context)
        }
    }

    /** Evaluates a constant term, for example an `input_term`. */
    fun evalTerm(source: String): Value? =
        compileModules(emptyList()).query("__x__ = ($source)", null).firstOrNull()?.get("__x__")
}

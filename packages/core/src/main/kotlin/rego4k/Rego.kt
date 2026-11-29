package rego4k

import org.http4k.format.Json
import rego4k.encoding.fromValue
import rego4k.encoding.toValue

/**
 * The entry point. Rego takes an http4k [Json] implementation as a parameter.
 * Thus documents (input, data and results) go in and come out as Jackson, Gson, Moshi or other nodes.
 * Rego converts each node to a [Value] and back (see `encoding/JsonNodes.kt`). It does not read or write JSON text.
 * The JSON text that policies read and write (for example `json.unmarshal`) is the job of
 * [rego4k.encoding.JsonReader] and [rego4k.encoding.JsonWriter], which give the same results as OPA.
 *
 * The engine has only the [builtins] that you give it. Operators such as `==` and `+` are builtins too.
 * The OPA standard library is one set of builtins (`StandardBuiltins.all`, in the `rego4k-builtins` module).
 * Your own builtins are the same as the standard ones. You can use them together with the standard library or in its place.
 *
 * ```
 * val rego = Rego(Jackson, StandardBuiltins.all + Builtin("hello", 1) { args -> Str("hello ${args.str(0)}") })
 * val policy = rego.compile(mapOf("policy.rego" to source))
 * val results = policy.query("data.example.allow", input = Jackson.parse("""{"user": "bob"}"""))
 * ```
 */
class Rego<NODE>(private val json: Json<NODE>, builtins: Builtins = Builtins.NONE) {
    private val engine = RegoEngine(builtins)

    fun compile(modules: Map<String, String>): Policy<NODE> = Policy(json, engine.compile(modules))

    class Policy<NODE> internal constructor(private val json: Json<NODE>, private val compiled: RegoEngine.Compiled) {
        /** Runs [query]. Returns one map of variable bindings for each solution. */
        fun query(query: String, input: NODE? = null, data: NODE? = null, strictBuiltinErrors: Boolean = false): List<Map<String, NODE>> =
            compiled.query(query, input?.let { json.toValue(it) }, data?.let { json.toValue(it) } ?: Obj.EMPTY, strictBuiltinErrors)
                .map { row -> row.mapValues { json.fromValue(it.value) } }

        /** Evaluates [query] and returns the value of its single expression. If the value is undefined, returns null. */
        fun eval(query: String, input: NODE? = null, data: NODE? = null): NODE? =
            query("__result__ = ($query)", input, data).firstOrNull()?.get("__result__")
    }
}

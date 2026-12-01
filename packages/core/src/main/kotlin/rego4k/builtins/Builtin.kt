package rego4k.builtins

import rego4k.types.ScalarType
import rego4k.values.Value
import rego4k.types.FunctionType
import rego4k.types.Type

/**
 * A builtin function. To create a builtin, use [Builtin.invoke] or [Builtin.generative].
 * A [Builtin.invoke] builtin gives one result or is undefined.
 * A [Builtin.generative] builtin gives any number of results, for example `walk`.
 *
 * The [type] of a builtin declares the types of its arguments and of its result. The compiler examines each call
 * of the builtin with it, as OPA's type checker does. A builtin that you make with an arity accepts arguments of
 * any type and gives a result of any type:
 * ```
 * Builtin("hello", Type.function(ScalarType.STRING, result = ScalarType.STRING)) { args -> Str("hello ${args.str(0)}") }
 * Builtin("pick", 3) { args -> if (args.bool(0)) args[1] else args[2] }   // (any, any, any) => any
 * ```
 *
 * To signal an error, an implementation throws [BuiltinException] or [OperandTypeException].
 * If strict builtin errors are not enabled, these errors make the call undefined.
 */
class Builtin private constructor(
    val name: String,
    val type: FunctionType,
    /** True for a [Builtin.generative] builtin. OPA calls such a builtin a relation. A `with` modifier cannot replace it. */
    internal val isGenerative: Boolean,
    /**
     * The names of the builtins that this builtin calls with [BuiltinContext.call], for example `yaml.unmarshal` for `http.send`.
     * Tree shaking of a bundle keeps these builtins with this builtin. A builtin that calls an other builtin must declare it here.
     */
    val calls: Set<String>,
    internal val impl: (BuiltinContext, List<Value>) -> List<Value>,
) {
    /** The number of input arguments. A call can pass one more argument. The evaluator unifies that argument with the result. */
    val arity: Int get() = type.args.size

    companion object {
        operator fun invoke(name: String, type: FunctionType, calls: Set<String> = emptySet(), fn: BuiltinContext.(List<Value>) -> Value?): Builtin =
            Builtin(name, type, isGenerative = false, calls) { ctx, args -> listOfNotNull(ctx.fn(args)) }

        /** A builtin with [arity] arguments of any type, and a result of any type. */
        operator fun invoke(name: String, arity: Int, fn: BuiltinContext.(List<Value>) -> Value?): Builtin =
            invoke(name, Type.anyFunction(arity), fn = fn)

        /**
         * Creates a builtin that gives any number of results. [fn] returns all the results of one call as a list.
         * The evaluator continues the query one time for each result, in the order of the list.
         * If the list is empty, the call is undefined.
         * [BuiltinContext.call] gives only the first result.
         *
         * For example, `walk(x, [path, value])` gives one result for each node of `x`:
         * ```
         * Builtin.generative("walk", Type.function("x" to Type.ANY, result = "output" to ArrayType(listOf(Type.arrayOf(Type.ANY), Type.ANY), null))) { args -> nodesOf(args[0]) }
         * ```
         */
        fun generative(name: String, type: FunctionType, fn: BuiltinContext.(List<Value>) -> List<Value>): Builtin =
            Builtin(name, type, isGenerative = true, calls = emptySet()) { ctx, args -> ctx.fn(args) }
    }
}

package rego4k.builtin

import rego4k.value.Value

/**
 * A builtin function. To create a builtin, use [Builtin.invoke] or [Builtin.generative].
 * A [Builtin.invoke] builtin gives one result or is undefined.
 * A [Builtin.generative] builtin gives any number of results, for example `walk`.
 *
 * To signal an error, an implementation throws [BuiltinException] or [OperandTypeException].
 * If strict builtin errors are not enabled, these errors make the call undefined.
 */
class Builtin private constructor(
    val name: String,
    /** The number of input arguments. A call can pass one more argument. The evaluator unifies that argument with the result. */
    val arity: Int,
    internal val impl: (BuiltinContext, List<Value>) -> List<Value>,
) {
    companion object {
        operator fun invoke(name: String, arity: Int, fn: BuiltinContext.(List<Value>) -> Value?): Builtin =
            Builtin(name, arity) { ctx, args -> listOfNotNull(ctx.fn(args)) }

        fun generative(name: String, arity: Int, fn: BuiltinContext.(List<Value>) -> List<Value>): Builtin =
            Builtin(name, arity) { ctx, args -> ctx.fn(args) }
    }
}

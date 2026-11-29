package rego4k

import rego4k.value.*

/** The facilities that a builtin can use during one query. The engine makes one context for each query. */
class BuiltinContext internal constructor(
    /** The builtins of the engine. A builtin can use another builtin with [call], for example `yaml.unmarshal`. */
    val builtins: Builtins,
) {
    /** The wall clock time for `time.now_ns`. It does not change during one query. */
    val nowNanos: Long = System.currentTimeMillis() * 1_000_000

    /** A memo for builtins that must return the same value for the same args in one query, for example `rand.intn`. */
    val memo: MutableMap<Any, Value> = HashMap()

    /** Calls the builtin [name] of the engine. Returns its first result, or null if it is undefined. The builtin must be in [builtins]. */
    fun call(name: String, vararg args: Value): Value? =
        (builtins[name] ?: error("no builtin $name")).impl(this, args.asList()).firstOrNull()
}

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

// ---------------------------------------------------------------- helpers that builtin authors use to read arguments

fun typeError(pos: Int, got: Value, vararg expected: String): OperandTypeException =
    OperandTypeException(
        "operand $pos must be ${if (expected.size == 1) expected[0] else "one of {${expected.joinToString(", ")}}"} but got ${got.typeName}"
    )

fun List<Value>.num(i: Int): Num = this[i] as? Num ?: throw typeError(i + 1, this[i], "number")
fun List<Value>.str(i: Int): String = (this[i] as? Str)?.value ?: throw typeError(i + 1, this[i], "string")
fun List<Value>.bool(i: Int): Boolean = (this[i] as? Bool)?.value ?: throw typeError(i + 1, this[i], "boolean")
fun List<Value>.arr(i: Int): Arr = this[i] as? Arr ?: throw typeError(i + 1, this[i], "array")
fun List<Value>.obj(i: Int): Obj = this[i] as? Obj ?: throw typeError(i + 1, this[i], "object")
fun List<Value>.set(i: Int): SetV = this[i] as? SetV ?: throw typeError(i + 1, this[i], "set")
fun List<Value>.int(i: Int): Int {
    val n = num(i)
    return n.toIntOrNull() ?: throw OperandTypeException("operand ${i + 1} must be integer number but got floating-point number")
}

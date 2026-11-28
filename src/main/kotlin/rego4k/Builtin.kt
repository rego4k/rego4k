package rego4k

/** Per-query facilities available to builtins. */
open class BuiltinContext(
    /** Wall clock for `time.now_ns`; constant for the duration of one query. */
    val nowNanos: Long = System.currentTimeMillis() * 1_000_000,
) {
    /** Memo for builtins that must return the same value for the same args within a query (e.g. `rand.intn`). */
    val memo: MutableMap<Any, Value> = HashMap()
}

/**
 * A builtin function. Create one with [Builtin.invoke] (one result or undefined) or [Builtin.generative]
 * (any number of results, e.g. `walk`).
 *
 * Implementations signal errors by throwing [BuiltinException] (or [OperandTypeException]); these make the
 * call undefined unless strict builtin errors are enabled.
 */
class Builtin private constructor(
    val name: String,
    /** Number of input arguments; a call may pass one more argument, which is unified with the result. */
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

// ---------------------------------------------------------------- argument helpers for builtin authors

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

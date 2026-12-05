package rego4k.builtins

import rego4k.builtins.calls.CallFilter
import rego4k.builtins.contexts.BuiltinContext
import rego4k.builtins.contexts.ProvidedBuiltinContext
import rego4k.builtins.contexts.PureBuiltinContext
import rego4k.values.Value
import rego4k.types.FunctionType
import rego4k.types.Type

/**
 * A builtin function. Each builtin is [Pure], [Provided] or [Impure], so that a reader knows if a query result can be
 * reproduced:
 * - A [Pure] builtin depends only on its arguments, for example `count`.
 * - A [Provided] builtin also reads a value that the runtime provides: the time of the query, the time zone data, the
 *   local zone or the runtime. For example `time.now_ns`. The query records each provided value that it reads.
 * - An [Impure] builtin reaches outside the query: randomness or the network. For example `rand.intn` and `http.send`.
 *   A record of its calls can give its results again.
 *
 * A [Pure.invoke], [Provided.invoke] or [Impure.invoke] builtin gives one result or is undefined. A [Pure.generative] builtin gives any number
 * of results, for example `walk`.
 *
 * The [type] of a builtin declares the types of its arguments and of its result. The compiler examines each call
 * of the builtin with it, as OPA's type checker does. A builtin that you make with an arity accepts arguments of
 * any type and gives a result of any type:
 * ```
 * Builtin.Pure("hello", Type.function(ScalarType.STRING, result = ScalarType.STRING)) { args -> Str("hello ${args.str(0)}") }
 * Builtin.Pure("pick", 3) { args -> if (args.bool(0)) args[1] else args[2] }   // (any, any, any) => any
 * Builtin.Provided("now", Type.function(result = ScalarType.NUMBER)) { Num(time.epochSecond) }
 * Builtin.Impure("dice", Type.function(result = ScalarType.NUMBER)) { Num(Random.nextInt(1, 7)) }
 * ```
 *
 * A builtin can have a [description] in Markdown. The `Builtins` of rego4k have the descriptions of OPA. A language
 * server shows the description of a builtin in its hover.
 *
 * To signal an error, an implementation throws [BuiltinException] or [OperandTypeException].
 * If strict builtin errors are not enabled, these errors make the call undefined.
 */
sealed class Builtin(
    val name: String,
    val type: FunctionType,
    /** True for a [Pure.generative] builtin. OPA calls such a builtin a relation. A `with` modifier cannot replace it. */
    val isGenerative: Boolean,
    /**
     * The names of the builtins that this builtin calls with [PureBuiltinContext.call], for example `yaml.unmarshal` for
     * `http.send`. Tree shaking of a bundle keeps these builtins with this builtin. A builtin that calls an other builtin
     * must declare it here. [Builtins] rejects a builtin that calls an impure builtin, and a pure builtin that calls a
     * provided builtin.
     */
    val calls: Set<String>,
    /** What the builtin does, in Markdown, or null if the builtin has no description. It does not change the evaluation. */
    val description: String?,
) {
    /** The number of input arguments. A call can pass one more argument. The evaluator unifies that argument with the result. */
    val arity: Int get() = type.args.size

    /**
     * A builtin that depends only on its arguments. The same arguments give the same result each time. It gets a
     * [PureBuiltinContext]: the context can call only pure builtins.
     *
     * A pure builtin can write output or wait, for example `trace` and `test.sleep`, because these do not change a result.
     *
     * The constructor is private, because a builtin that is not generative must give at most one value. The functions
     * of the companion make the implementation of each kind.
     */
    class Pure private constructor(
        name: String,
        type: FunctionType,
        isGenerative: Boolean,
        calls: Set<String>,
        description: String?,
        val impl: (PureBuiltinContext, List<Value>) -> List<Value>,
    ) : Builtin(name, type, isGenerative, calls, description) {
        companion object {
            @JvmStatic
            @JvmName("create")
            operator fun invoke(
                name: String,
                type: FunctionType,
                calls: Set<String> = emptySet(),
                description: String? = null,
                fn: PureBuiltinContext.(List<Value>) -> Value?,
            ): Pure = Pure(name, type, isGenerative = false, calls, description) { context, args -> listOfNotNull(context.fn(args)) }

            /** A pure builtin with [name], [type], and implementation [fn], for Java callers. */
            @JvmStatic
            fun of(name: String, type: FunctionType, fn: PureBuiltinContext.(List<Value>) -> Value?): Pure =
                invoke(name, type, fn = fn)

            /** A builtin with [arity] arguments of any type, and a result of any type. */
            @JvmStatic
            @JvmName("of")
            operator fun invoke(name: String, arity: Int, fn: PureBuiltinContext.(List<Value>) -> Value?): Pure =
                invoke(name, Type.anyFunction(arity), fn = fn)

            /**
             * Creates a builtin that gives any number of results. [fn] returns all the results of one call as a list.
             * The evaluator continues the query one time for each result, in the order of the list.
             * If the list is empty, the call is undefined.
             * [PureBuiltinContext.call] gives only the first result.
             *
             * For example, `walk(x, [path, value])` gives one result for each node of `x`:
             * ```
             * Builtin.Pure.generative("walk", Type.function("x" to Type.ANY, result = "output" to ArrayType(listOf(Type.arrayOf(Type.ANY), Type.ANY), null))) { args -> nodesOf(args[0]) }
             * ```
             */
            @JvmStatic
            fun generative(name: String, type: FunctionType, description: String? = null, fn: PureBuiltinContext.(List<Value>) -> List<Value>): Pure =
                Pure(name, type, isGenerative = true, calls = emptySet(), description) { context, args -> context.fn(args) }
        }
    }

    /**
     * A builtin that depends on its arguments and on values that the runtime provides: the time of the query, the time
     * zone data, the local zone or the runtime. It gets a [ProvidedBuiltinContext], which gives these values and
     * records each value that the builtin reads. The runtime can give a recorded value again, so a query that calls a
     * provided builtin can be reproduced. A pure `Rego` accepts a provided builtin.
     *
     * The constructor is private, because the builtin must give at most one value. The function of the companion makes
     * the implementation.
     */
    class Provided private constructor(
        name: String,
        type: FunctionType,
        calls: Set<String>,
        description: String?,
        val impl: (ProvidedBuiltinContext, List<Value>) -> List<Value>,
    ) : Builtin(name, type, isGenerative = false, calls, description) {
        companion object {
            @JvmStatic
            @JvmName("create")
            operator fun invoke(
                name: String,
                type: FunctionType,
                calls: Set<String> = emptySet(),
                description: String? = null,
                fn: ProvidedBuiltinContext.(List<Value>) -> Value?,
            ): Provided = Provided(name, type, calls, description) { context, args -> listOfNotNull(context.fn(args)) }

            /** A provided builtin with [name], [type], and implementation [fn], for Java callers. */
            @JvmStatic
            fun of(name: String, type: FunctionType, fn: ProvidedBuiltinContext.(List<Value>) -> Value?): Provided =
                invoke(name, type, fn = fn)
        }
    }

    /**
     * A builtin whose call reaches outside the query: randomness or the network. A new call can give another result. A
     * `CallRecorder` can record each call with its [record] filter, and a `CallReplay` gives the recorded results again,
     * so a query that calls it can be reproduced from the record. It gets a [BuiltinContext], which has a memo for the
     * query. A pure `Rego` rejects an impure builtin.
     *
     * The constructor is private, because the builtin must give at most one value. The function of the companion makes
     * the implementation.
     */
    class Impure private constructor(
        name: String,
        type: FunctionType,
        calls: Set<String>,
        description: String?,
        /** The parts of a call that a record may hold (see [CallFilter]). By default, no record holds a call. */
        val record: CallFilter,
        val impl: (BuiltinContext, List<Value>) -> List<Value>,
    ) : Builtin(name, type, isGenerative = false, calls, description) {
        companion object {
            @JvmStatic
            @JvmName("create")
            operator fun invoke(
                name: String,
                type: FunctionType,
                calls: Set<String> = emptySet(),
                description: String? = null,
                record: CallFilter = CallFilter.NONE,
                fn: BuiltinContext.(List<Value>) -> Value?,
            ): Impure = Impure(name, type, calls, description, record) { context, args -> listOfNotNull(context.fn(args)) }

            /** An impure builtin with [name], [type], and implementation [fn], for Java callers. */
            @JvmStatic
            fun of(name: String, type: FunctionType, fn: BuiltinContext.(List<Value>) -> Value?): Impure =
                invoke(name, type, fn = fn)
        }
    }
}

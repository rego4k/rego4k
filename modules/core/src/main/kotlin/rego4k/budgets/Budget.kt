package rego4k.budgets

import kotlin.time.Duration
import kotlin.time.toJavaDuration
import kotlin.time.toKotlinDuration

/**
 * The limits of one evaluation: a [time] and a number of [steps]. If an evaluation uses more, it stops with the error
 * `eval_cancel_error` (see [BudgetMeter]). Give a budget to `Rego` for all its queries, or to `Prepared.result` for one
 * query.
 *
 * - [time] is the time from the start of the evaluation. The evaluator reads the clock after each 1024 steps, so an
 *   evaluation can use a little more time than [time].
 * - [steps] limits the work and the memory of the evaluation. The evaluator spends one step for each body, each
 *   item of an iteration and each call. A builtin also spends one step for each item or character of its result.
 *
 * A time alone does not limit the memory: `numbers.range(1, 1000000000)` can use all the memory before the time is
 * over. Thus a server that evaluates the policies of other people needs both limits.
 *
 * ```
 * val rego = Rego(Builtins.Pure.stdlib(Re2Engine), budget = Budget(time = 2.seconds, steps = 1_000_000))
 * ```
 */
data class Budget(
    val time: Duration = Duration.INFINITE,
    val steps: Long = Long.MAX_VALUE
) {
    init {
        require(time.isPositive()) { "the time of a budget must be positive: $time" }
        require(steps > 0) { "the steps of a budget must be positive: $steps" }
    }

    /** Creates a budget with a [java.time.Duration] [time] limit and an optional [steps] limit. */
    @JvmOverloads
    constructor(time: java.time.Duration, steps: Long = Long.MAX_VALUE) : this(time.toKotlinDuration(), steps)

    /** The time limit as a [java.time.Duration], or null if this budget has no time limit. */
    val timeLimit: java.time.Duration?
        get() = if (time.isInfinite()) null else time.toJavaDuration()

    companion object {
        /** No limits. This is the budget of a `Rego` by default. */
        @JvmField
        val UNLIMITED = Budget()

        /** A budget with only a [steps] limit and no time limit. */
        @JvmStatic
        fun ofSteps(steps: Long): Budget = Budget(steps = steps)
    }
}

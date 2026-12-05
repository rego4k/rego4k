package rego4k.budgets

import rego4k.errors.RegoException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.toJavaDuration

/**
 * Counts the steps of one evaluation against its [budget], from the time [start] (a value of [System.nanoTime]).
 * The engine makes one meter for each query, and each builtin gets it in its context. If the evaluation uses more
 * than its budget, [spend] throws OPA's error of a cancelled query: the code [CANCEL] and the message [MESSAGE], with
 * the limit after it.
 *
 * After the meter throws, each later call of [spend] throws again. Thus code that catches the error, for example the
 * evaluation of a lazy `with` value, cannot continue the evaluation.
 *
 * A builtin that can make a large value from small arguments spends the steps before it makes the value:
 *
 * ```
 * Builtin.Pure("repeat", 2) { args ->
 *     val count = args.num(1).toIntOrNull() ?: return@Pure null
 *     meter.spend(count.toLong())
 *     Str(args.str(0).repeat(count))
 * }
 * ```
 */
class BudgetMeter @JvmOverloads constructor(val budget: Budget, private val start: Long = System.nanoTime()) {
    /** The steps that the evaluation spent. */
    var used = 0L
        private set

    /** The value of [used] at which [spend] examines the limits again. */
    private var next = minOf(CLOCK_STEPS, budget.steps)

    /** Spends [steps]. If the evaluation used more than its budget, it throws a [RegoException] with the code [CANCEL]. */
    @JvmOverloads
    fun spend(steps: Long = 1) {
        used += steps
        if (used >= next) examine()
    }

    /**
     * The time that is left in the budget. A builtin that waits, for example `test.sleep`, waits at most this time,
     * and then calls [examine].
     */
    val remaining: Duration get() = if (budget.time.isInfinite()) Duration.INFINITE else (budget.time - (System.nanoTime() - start).nanoseconds)

    /** The remaining time as a [java.time.Duration], or null if this budget has no time limit. */
    val remainingTime: java.time.Duration?
        get() = if (budget.time.isInfinite()) null else remaining.toJavaDuration()

    /**
     * Examines the steps and the time now. If the evaluation used more than its budget, it throws a [RegoException] with
     * the code [CANCEL]. [spend] calls it after each 1024 steps.
     */
    fun examine() {
        if (used > budget.steps) throw cancelled("the evaluation used more than ${budget.steps} steps")
        if (budget.time.isFinite() && System.nanoTime() - start > budget.time.inWholeNanoseconds) {
            next = used
            throw cancelled("the evaluation took more than ${budget.time}")
        }
        next = if (budget.steps - used < CLOCK_STEPS) budget.steps + 1 else used + CLOCK_STEPS
    }

    private fun cancelled(reason: String) = RegoException(CANCEL, "$MESSAGE: $reason")

    companion object {
        /** The code of OPA's error for a query that the caller cancelled (`topdown.CancelErr`). */
        const val CANCEL = "eval_cancel_error"

        /** The message of OPA's error for a cancelled query. */
        const val MESSAGE = "caller cancelled query execution"

        /** The number of steps between two readings of the clock. */
        private const val CLOCK_STEPS = 1024L
    }
}

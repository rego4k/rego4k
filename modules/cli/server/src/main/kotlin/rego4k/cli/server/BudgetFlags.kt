package rego4k.cli.server

import rego4k.Rego
import rego4k.budgets.Budget
import rego4k.BudgetedRego
import rego4k.cli.flags.CommandLine
import rego4k.cli.flags.Flag
import rego4k.cli.flags.FlagType
import rego4k.cli.flags.UsageException
import kotlin.time.Duration

/**
 * The flags of the budget of each evaluation of `rego4k run --server` (see [Budget]):
 * - `--budget-time <duration>`: the time of each evaluation, in the format of Kotlin's `Duration`, for example `2s`,
 *   `500ms` or `1m 30s`.
 * - `--budget-steps <steps>`: the steps of each evaluation, for example `100000`.
 *
 * Each flag is optional. Without a flag, the evaluations have the budget of the `Rego` of the command. OPA has no
 * budget, so the server of `opa run --server` has no limit.
 */
object BudgetFlags {
    val flags = listOf(
        Flag("budget-time", null, FlagType.Text),
        Flag("budget-steps", null, FlagType.Text),
    )

    /** The [rego] with the budget of [line], or [rego] if [line] has no flag of a budget. If a value is not valid, this function throws a [UsageException]. */
    fun budgeted(rego: Rego, line: CommandLine): Rego {
        val time = line.text("budget-time")?.let(::time)
        val steps = line.text("budget-steps")?.let(::steps)
        if (time == null && steps == null) return rego
        return BudgetedRego(rego, Budget(time ?: rego.budget.time, steps ?: rego.budget.steps))
    }

    private fun time(text: String): Duration {
        val time = Duration.parseOrNull(text) ?: throw UsageException("the value of --budget-time is a duration, for example 2s or 500ms: $text")
        if (!time.isPositive()) throw UsageException("the value of --budget-time must be positive: $text")
        return time
    }

    private fun steps(text: String): Long {
        val steps = text.toLongOrNull() ?: throw UsageException("the value of --budget-steps is a whole number, for example 100000: $text")
        if (steps <= 0) throw UsageException("the value of --budget-steps must be positive: $text")
        return steps
    }
}

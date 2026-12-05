package rego4k.fuzz.budget

import rego4k.Rego
import rego4k.budgets.Budget
import rego4k.budgets.BudgetMeter
import rego4k.builtins.Builtins
import rego4k.errors.RegoException
import rego4k.fuzz.targets.Case
import rego4k.fuzz.targets.Examiner
import rego4k.fuzz.targets.PropertyBreak
import rego4k.fuzz.targets.Target
import rego4k.fuzz.targets.Verdict
import rego4k.full.stdlib
import rego4k.re2.Re2Engine
import rego4k.values.Arr
import rego4k.values.Num
import rego4k.values.Value
import kotlin.random.Random
import kotlin.time.Duration.Companion.seconds

/**
 * The evaluation budget stops a pathological query. The target makes a query whose smallest amount of work is more than
 * the steps of the budget: a comprehension that iterates over the input many times, or a builtin that makes a large
 * value from small arguments (for example `numbers.range`). A builtin that makes a large value must spend the steps of
 * the value before it makes it (see [BudgetMeter]). The property is: the query stops with the error
 * `eval_cancel_error`. If it finishes without the error, a builtin ran past the budget, and this protects the public demo.
 *
 * The step budget does not depend on the speed of the machine, so the target is deterministic. The sizes are bounded, so
 * a query that does not stop uses bounded memory, and the fuzzer finds it as a crash or a time-out, not a crash of the JVM.
 */
class EvaluationBudget : Target<BudgetCase> {
    override val name = "budget/limits"
    override val code = listOf("rego4k.evaluator", "rego4k.budgets", "rego4k.stdlib")
    override val gateCount = 120

    override fun cases(seed: Long, index: Int): List<BudgetCase> {
        val rng = Random(seed * 1_000_003 + index)
        val steps = 1_000L + rng.nextLong(49_000)
        return listOf(if (rng.nextBoolean()) iteration(seed, index, rng, steps) else largeResult(seed, index, rng, steps))
    }

    /** A comprehension that iterates over the input array a square number of times, more than [steps]. */
    private fun iteration(seed: Long, index: Int, rng: Random, steps: Long): BudgetCase {
        val size = (Math.sqrt(steps.toDouble() * 4).toInt() + 1 + rng.nextInt(400)).coerceAtMost(1500)
        val input = Arr((1..size).map { Num(it) })
        val query = "[1 | some a in input; some b in input; a == b; false]"
        return BudgetCase("bud$seed-$index/iteration", query, input, steps)
    }

    /**
     * A builtin that makes a large value from small arguments. The result binds a variable directly, so only the spend
     * of the builtin can stop the query, not the step of an iteration over the result. The size is more than [steps],
     * but at most about two million, so the memory is bounded if the builtin does not spend its steps.
     */
    private fun largeResult(seed: Long, index: Int, rng: Random, steps: Long): BudgetCase {
        val n = (steps * 8 + rng.nextLong(2_000_000)).coerceAtMost(2_000_000)
        // "10.0.0.0/12" has 1048576 addresses, which is more than the steps of any budget of this target.
        val query = when (rng.nextInt(3)) {
            0 -> "x := numbers.range(1, $n)"
            1 -> "x := numbers.range_step(1, $n, 1)"
            else -> "x := net.cidr_expand(\"10.0.0.0/12\")"
        }
        return BudgetCase("bud$seed-$index/large-result", query, null, steps)
    }

    override fun examiner() = object : Examiner<BudgetCase> {
        private val policy = REGO.compile(emptyMap())

        override fun examine(case: BudgetCase): Verdict {
            val budget = Budget(steps = case.steps, time = 20.seconds)
            return try {
                policy.prepare(case.query).result(input = case.input, budget = budget)
                // The query finished, but its smallest amount of work is more than the budget. A builtin did not spend its steps.
                PropertyBreak("BUDGET_NOT_ENFORCED", "BUDGET_NOT_ENFORCED", "the query finished with ${case.steps} steps of budget", "the query finished within ${case.steps} steps, so a builtin ran past the budget\n\n${case.text}")
            } catch (e: RegoException) {
                when (e.code) {
                    BudgetMeter.CANCEL -> Verdict.Holds
                    else -> Verdict.Skipped("the query gave the error ${e.code}")
                }
            } catch (e: Throwable) {
                PropertyBreak("CRASH", "CRASH | ${e.javaClass.simpleName}", "the evaluation threw $e", "the evaluation threw $e, not an eval_cancel_error\n\n${case.text}")
            }
        }
    }

    private companion object {
        /** The engine with all the builtins and no budget. Each case gives its own budget to `result`. */
        val REGO = Rego(Builtins.stdlib(Re2Engine))
    }
}

/** A case of the budget target: the [query] runs with the [input] and a budget of [steps] steps. */
class BudgetCase(override val name: String, val query: String, val input: Value?, val steps: Long) : Case {
    override val size get() = query.length
    override val text get() = "name: $name\nsteps: $steps\ninput: ${(input as? Arr)?.items?.size?.let { "array of $it" } ?: "none"}\n# the query must stop with eval_cancel_error:\nquery: $query\n"
}

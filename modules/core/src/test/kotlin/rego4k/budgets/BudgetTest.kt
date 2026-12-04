package rego4k.budgets

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.BudgetedRego
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.errors.RegoException
import rego4k.values.Arr
import rego4k.values.Num
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class BudgetTest {
    private val source = """
        package p

        # For n items, n * n * n solutions: with 2000 items, this takes some minutes.
        cubes := [1 | some a in input; some b in input; some c in input]

        # The same iterations, but each fails at once.
        none := [1 | some a in input; some b in input; some c in input; [a, b, c] = [0, 0, 0]]

        # The walk of a ref tries each key, and the continuation fails at once.
        pairs := [1 | input[_] = input[_]]

        small := [x | some x in [1, 2, 3]]
    """.trimIndent()

    /** The core has no builtins, so the policy uses only `=` and `:=`, which the evaluator handles. */
    private fun policy(budget: Budget) = Rego(budget = budget).compile(mapOf(RegoFileName("p.rego") to RegoFile(source)))

    private val items = Arr((1..2000).map { Num(it) })

    private fun cancelled(budget: Budget, query: String): RegoException =
        assertThrows<RegoException> { policy(budget).prepare(query).result(input = items) }

    @Test
    fun `a policy that would run for minutes stops at the time of its budget`() {
        val start = System.nanoTime()
        val error = cancelled(Budget(time = 300.milliseconds), "data.p.cubes")
        val took = (System.nanoTime() - start) / 1_000_000
        assertEquals(BudgetMeter.CANCEL, error.code)
        assertEquals("caller cancelled query execution: the evaluation took more than 300ms", error.message)
        assertTrue(took < 5_000, "the evaluation took $took ms")
    }

    @Test
    fun `iterations that fail at once spend steps too`() {
        assertEquals(BudgetMeter.CANCEL, cancelled(Budget(time = 300.milliseconds), "data.p.none").code)
        assertEquals(BudgetMeter.CANCEL, cancelled(Budget(steps = 100_000), "data.p.pairs").code)
    }

    @Test
    fun `a comprehension stops at the steps of its budget`() {
        val error = cancelled(Budget(steps = 100_000), "data.p.cubes")
        assertEquals("caller cancelled query execution: the evaluation used more than 100000 steps", error.message)
        assertEquals("eval_cancel_error: caller cancelled query execution: the evaluation used more than 100000 steps", error.fullMessage)
    }

    @Test
    fun `a policy in its budget gives the same result`() {
        val small = Arr(listOf(Num(1), Num(2), Num(3)))
        assertEquals(small, policy(Budget(time = 10.seconds, steps = 1000)).eval("data.p.small"))
        assertEquals(small, policy(Budget.UNLIMITED).eval("data.p.small"))
    }

    @Test
    fun `the budget of a query replaces the budget of the Rego`() {
        val prepared = policy(Budget(steps = 10)).prepare("data.p.small")
        assertThrows<RegoException> { prepared.result() }
        assertEquals(1, prepared.result(budget = Budget.UNLIMITED).solutions.size)
    }

    @Test
    fun `a BudgetedRego gives its budget to each policy that it compiles`() {
        val rego = BudgetedRego(Rego(), Budget(steps = 10))
        val policy = rego.compile(mapOf(RegoFileName("p.rego") to RegoFile(source)))
        assertEquals(Budget(steps = 10), policy.rego.budget)
        assertEquals(BudgetMeter.CANCEL, assertThrows<RegoException> { policy.eval("data.p.small") }.code)
        assertEquals(Budget(steps = 10), rego.compileModules(emptyList()).rego.budget)
        assertEquals(Num(3), rego.evalTerm("3"))
    }

    @Test
    fun `the partial evaluation spends steps too`() {
        val error = assertThrows<RegoException> {
            policy(Budget(steps = 1000)).partial("data.p.cubes", input = items, unknowns = listOf("data.unknown"))
        }
        assertEquals(BudgetMeter.CANCEL, error.code)
    }

    @Test
    fun `after the meter throws, each spend throws again`() {
        val meter = BudgetMeter(Budget(steps = 5))
        meter.spend(5)
        assertThrows<RegoException> { meter.spend() }
        assertThrows<RegoException> { meter.spend(0) }
        assertEquals(6, meter.used)
    }

    @Test
    fun `a budget must have a positive time and positive steps`() {
        assertThrows<IllegalArgumentException> { Budget(time = 0.seconds) }
        assertThrows<IllegalArgumentException> { Budget(steps = 0) }
    }
}

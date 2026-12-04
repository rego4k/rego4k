package rego4k

import rego4k.budgets.Budget
import rego4k.ast.Module
import rego4k.values.Value

/**
 * The [rego] with another [budget]. It has the same parts as [rego], and each policy that it compiles evaluates its
 * queries with the [budget]. Use it to limit the evaluations of a `Rego` that you did not make, for example the `Rego`
 * of a command line.
 *
 * ```
 * val limited = BudgetedRego(rego, Budget(time = 2.seconds, steps = 100_000))
 * ```
 */
class BudgetedRego(val rego: Rego, override val budget: Budget) : Rego by rego {
    override fun compile(modules: Map<RegoFileName, RegoFile>): Rego.Policy = Rego.Policy(this, rego.compile(modules).cached)

    override fun compileModules(modules: List<Module>): Rego.Policy = Rego.Policy(this, rego.compileModules(modules).cached)

    override fun evalTerm(source: String): Value? = compileModules(emptyList()).eval(source)
}

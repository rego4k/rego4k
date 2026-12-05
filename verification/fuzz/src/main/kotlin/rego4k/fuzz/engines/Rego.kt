package rego4k.fuzz.engines

import rego4k.Rego
import rego4k.budgets.Budget
import rego4k.builtins.Builtins
import rego4k.full.stdlib
import rego4k.re2.Re2Engine

/** All the builtins of OPA's library, with the regex engine of OPA. */
val BUILTINS = Builtins.stdlib(Re2Engine)

/**
 * The steps of an evaluation in a target. Some generated programs take exponential time in OPA too, for example the
 * partial evaluation of `every` over an object with 8 members. Steps do not depend on the speed of the machine.
 */
val BUDGET = Budget(steps = 200_000)

/** An engine for the targets that compare rego4k with itself. It keeps no state, so the threads share it. */
val REGO = Rego(BUILTINS, budget = BUDGET)

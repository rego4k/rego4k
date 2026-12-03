package rego4k.evaluator.rules

import rego4k.ast.terms.*
import rego4k.ast.Rule
import rego4k.values.*
import rego4k.evaluator.analysis.constantValue
import rego4k.evaluator.contexts.Env
import rego4k.optins.Rego4kVolatile

/**
 * The constant value of the head of [branch], or null if the head is not a constant.
 *
 * The evaluator can stop at the first solution of the branches of complete rules or functions, as OPA does
 * (`IndexResult.EarlyExit`), if each rule and each `else` branch has a constant value, and all these values are the same.
 * Then the other solutions cannot give another value. Thus OPA does not evaluate them, and does not report their errors.
 * OPA decides it for the candidates of its rule index. [RuleIndexes] gives the constant of each branch to the index, and
 * each lookup of the index decides it (see [rego4k.evaluator.rules.indexes.Lookup]).
 *
 * ```rego
 * allow if input.admin
 * allow if input.owner          # true: both rules give true
 *
 * p := 1 if input.a
 * p := x if x := input.b        # false: x is not a constant
 * ```
 */
@Rego4kVolatile fun headConstant(branch: Rule.Defined): Value? = constantValue(branch.head.value ?: Scalar(Bool.TRUE), Env())

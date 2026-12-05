package rego4k.fuzz.differential

import rego4k.fuzz.FuzzCase
import rego4k.fuzz.PolicyCase
import rego4k.fuzz.PolicyTarget
import rego4k.fuzz.comparison.Outcome
import rego4k.fuzz.comparison.differenceOf
import rego4k.fuzz.engines.Engine
import rego4k.fuzz.engines.Rego4kEngine
import rego4k.fuzz.targets.Examiner
import rego4k.fuzz.targets.Verdict

/**
 * rego4k gives the result of OPA (differential testing). [opa] makes the engine of OPA, the oracle, for one thread.
 * [builtins] are the names of the builtins of OPA. [policies] gives the cases.
 */
class OpaTarget(
    override val name: String,
    override val code: List<String>,
    override val gateCount: Int,
    private val builtins: Set<String>,
    private val opa: () -> Engine,
    override val seeded: Boolean = true,
    private val policies: (seed: Long, index: Int) -> List<PolicyCase>,
) : PolicyTarget {
    override fun cases(seed: Long, index: Int) = policies(seed, index)

    override fun examiner() = object : Examiner<PolicyCase> {
        private val rego4k = Rego4kEngine()
        private val oracle = opa()

        override fun examine(case: PolicyCase): Verdict = verdict(case.case, rego4k.eval(case.case), oracle.eval(case.case))

        override fun close() = oracle.close()
    }

    private fun verdict(case: FuzzCase, rego4k: Outcome, opa: Outcome): Verdict = when {
        opa is Outcome.Unsupported -> Verdict.Skipped("OPA cannot run the case: ${opa.reason.substringBefore(':')}")
        else -> differenceOf(rego4k, opa)?.let { OpaDifference(case, it, builtins) } ?: Verdict.Holds
    }
}

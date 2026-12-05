package rego4k.fuzz.shaking

import rego4k.Rego
import rego4k.bundles.shaking.shake
import rego4k.fuzz.FuzzCase
import rego4k.fuzz.PolicyCase
import rego4k.fuzz.PolicyFault
import rego4k.fuzz.PolicyTarget
import rego4k.fuzz.comparison.Outcome
import rego4k.fuzz.comparison.differenceOf
import rego4k.fuzz.engines.BUDGET
import rego4k.fuzz.engines.BUILTINS
import rego4k.fuzz.engines.REGO
import rego4k.fuzz.engines.Opa
import rego4k.fuzz.engines.outcome
import rego4k.fuzz.generation.Programs
import rego4k.fuzz.targets.Examiner
import rego4k.fuzz.targets.Verdict
import java.io.File

/**
 * The query has the same result on the shaken bundle as on the whole bundle. rego4k evaluates the shaken bundle with only
 * the builtins that the bundle lists. A case is a generated program, without and with strict builtin errors.
 */
class ShakenResults(private val programs: Programs) : PolicyTarget {
    override val name = "shaking/results"
    override val code = SHAKING
    override val gateCount = 1500

    override fun cases(seed: Long, index: Int): List<PolicyCase> {
        val program = programs.withEntrypoint(seed, index)
        return listOf(PolicyCase.of("g$seed-$index/shaken", program), PolicyCase.of("g$seed-$index/shaken-strict", program.copy(strict = true)))
    }

    override fun examiner() = Examiner<PolicyCase> { case -> verdict(case.case) { policy, builtins -> outcome(Rego(BUILTINS.only(builtins), budget = BUDGET), policy) } }
}

/** The query has the same result in OPA on the shaken bundle as on the whole bundle. */
class ShakenResultsInOpa(private val programs: Programs, private val opa: File) : PolicyTarget {
    override val name = "shaking/results-in-opa"
    override val code = SHAKING
    override val gateCount = 300

    override fun cases(seed: Long, index: Int) = listOf(PolicyCase.of("g$seed-$index/shaken-in-opa", programs.withEntrypoint(seed, index)))

    override fun examiner() = object : Examiner<PolicyCase> {
        private val engine = Opa(opa)

        override fun examine(case: PolicyCase) = verdict(case.case) { policy, _ -> engine.eval(policy) }

        override fun close() = engine.close()
    }
}

/** Compares the result of the [case] on the whole and on the shaken bundle. [evaluate] evaluates a policy with the builtins of the given names. */
private fun verdict(case: FuzzCase, evaluate: (FuzzCase, Set<String>) -> Outcome): Verdict {
    val bundle = case.bundle() ?: return DOES_NOT_COMPILE
    val whole = evaluate(case.on(bundle), BUILTINS.types.keys)
    if (whole is Outcome.Unsupported) return Verdict.Skipped("OPA cannot run the case: ${whole.reason.substringBefore(':')}")
    val shaken = bundle.shake(REGO, ENTRYPOINT)
    // A shaken bundle that OPA cannot run is a fault, so the comparison gets it as an error.
    val actual = evaluate(case.on(shaken.bundle), shaken.builtins).let { if (it is Outcome.Unsupported) Outcome.Failure("unsupported", it.reason) else it }
    return differenceOf(actual, whole)?.let { PolicyFault(it, case, "the whole bundle", "the shaken bundle with the builtins ${shaken.builtins}") } ?: Verdict.Holds
}

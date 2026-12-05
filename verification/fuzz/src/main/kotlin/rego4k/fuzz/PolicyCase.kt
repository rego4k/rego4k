package rego4k.fuzz

import rego4k.fuzz.generation.Program
import rego4k.fuzz.generation.changes.smaller
import rego4k.fuzz.targets.Case
import rego4k.fuzz.targets.Target

/** A case with a policy. If it comes from a generated [program], the shrinker can make it smaller. */
data class PolicyCase(val case: FuzzCase, val program: Program?) : Case {
    override val name get() = case.name
    override val size get() = case.modules.sumOf { it.length } + case.query.length
    override val text get() = "cases:\n" + caseYaml(case, emptyList())

    companion object {
        /** The case of the generated [program] with the [name]. */
        fun of(name: String, program: Program) = PolicyCase(program.case(name), program)
    }
}

/** A [Target] whose cases have a policy. */
interface PolicyTarget : Target<PolicyCase> {
    override fun smaller(case: PolicyCase): Sequence<PolicyCase> = case.program?.let(::smaller).orEmpty().map { PolicyCase.of(case.name, it) }
}

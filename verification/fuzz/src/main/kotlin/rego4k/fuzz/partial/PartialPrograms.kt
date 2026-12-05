package rego4k.fuzz.partial

import rego4k.fuzz.PolicyCase
import rego4k.fuzz.comparison.Json
import rego4k.fuzz.generation.Program
import rego4k.fuzz.generation.Programs
import rego4k.fuzz.generation.changes.isRefName
import rego4k.fuzz.generation.name
import rego4k.fuzz.generation.changes.unknownPart
import rego4k.partial.PartialOptions
import kotlin.random.Random

/**
 * The program at the [index] of the [seed], with random unknowns and random options of the partial evaluation:
 * - the unknowns are the input, a member of the input, a document of the base data, or two of them,
 * - half of the programs have the default options. The others do not inline a rule, inline no rule that depends on an
 *   unknown, or call the nondeterministic builtins.
 */
fun Programs.partial(seed: Long, index: Int): Program {
    val program = program(seed, index)
    val random = Random(seed * 1_000_081 + index)
    val documents = (Json.parse(program.data) as Json.Object)["d"] as Json.Object
    val member = documents.members.keys.filter(::isRefName).randomOrNull(random)
    val parts = listOfNotNull("input", unknownPart(program.input), "data.d", "data.p.base", member?.let { "data.d.$it" })
    val rules = program.modules.flatMap { m -> m.rules.map { "data.${m.pkg}.${it.name}" } }
    val options = when (random.nextInt(6)) {
        0 -> PartialOptions(disableInlining = listOfNotNull(rules.randomOrNull(random)))
        1 -> PartialOptions(shallowInlining = true)
        2 -> PartialOptions(nondeterministicBuiltins = true)
        else -> PartialOptions()
    }
    return program.copy(unknowns = parts.shuffled(random).take(random.nextInt(1, 3)).distinct(), options = options)
}

/** The forms of the [case] with fewer unknowns or with the default options. */
fun simplerUnknowns(case: PolicyCase): Sequence<PolicyCase> = sequence {
    val program = case.program!!
    if (program.options != PartialOptions()) yield(PolicyCase.of(case.name, program.copy(options = PartialOptions())))
    val unknowns = program.unknowns.orEmpty()
    if (unknowns.size > 1) for (unknown in unknowns) yield(PolicyCase.of(case.name, program.copy(unknowns = unknowns - unknown)))
}

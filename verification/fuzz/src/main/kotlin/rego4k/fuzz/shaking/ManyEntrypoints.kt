package rego4k.fuzz.shaking

import rego4k.bundles.Bundle
import rego4k.bundles.shaking.shake
import rego4k.fuzz.PolicyCase
import rego4k.fuzz.PolicyFault
import rego4k.fuzz.PolicyTarget
import rego4k.fuzz.comparison.differenceOf
import rego4k.fuzz.engines.outcome
import rego4k.fuzz.engines.REGO
import rego4k.fuzz.generation.Programs
import rego4k.fuzz.generation.name
import rego4k.fuzz.quoted
import rego4k.fuzz.targets.Examiner
import rego4k.fuzz.targets.Verdict

/**
 * The laws of shakes for more than one entrypoint: the query, with the first rule or
 * the first package of the program.
 * - To shake a shaken bundle again changes nothing.
 * - The order of the entrypoints changes nothing.
 * - A shake for two entrypoints, and then for one of them, gives the same bundle as a shake for that one.
 * - Each entrypoint has the same result on the shake for two entrypoints as on the whole bundle.
 */
class ManyEntrypoints(private val programs: Programs) : PolicyTarget {
    override val name = "shaking/many-entrypoints"
    override val code = SHAKING
    override val gateCount = 500

    override fun cases(seed: Long, index: Int) = listOf(PolicyCase.of("g$seed-$index/entrypoints", programs.withEntrypoint(seed, index)))

    override fun examiner() = Examiner<PolicyCase> { case ->
        val bundle = case.case.bundle() ?: return@Examiner DOES_NOT_COMPILE
        val module = case.program!!.modules.firstOrNull { it.rules.isNotEmpty() } ?: return@Examiner Verdict.Skipped("the program has no rules")
        val pkg = module.pkg.replace('.', '/')
        listOf(pkg, "$pkg/${module.rules.first().name}").firstNotNullOfOrNull { fault(case, bundle, it) } ?: Verdict.Holds
    }

    /** The first law that does not hold for the query and the [other] entrypoint, or null. */
    private fun fault(case: PolicyCase, bundle: Bundle, other: String): PolicyFault? {
        val alone = bundle.shake(REGO, ENTRYPOINT)
        val both = bundle.shake(REGO, ENTRYPOINT, other)
        val laws = mapOf(
            "again" to (alone to alone.bundle.shake(REGO, ENTRYPOINT)),
            "order" to (both to bundle.shake(REGO, other, ENTRYPOINT)),
            "then the query" to (alone to both.bundle.shake(REGO, ENTRYPOINT)),
            "then the other entrypoint" to (bundle.shake(REGO, other) to both.bundle.shake(REGO, other)),
        )
        for ((law, shakes) in laws) {
            val (expected, actual) = shakes.toList().map(::text)
            if (expected != actual) return PolicyFault("BYTES", "BYTES | $law", case.case, "one shake: $expected", "with the entrypoint $other: $actual")
        }
        for (query in listOf(case.case.query, "x = data${other.split('/').joinToString("") { "[${quoted(it)}]" }}")) {
            val asked = case.case.copy(query = query)
            val difference = differenceOf(outcome(REGO, asked.on(both.bundle)), outcome(REGO, asked.on(bundle)))
            if (difference != null) return PolicyFault(difference, asked, "the whole bundle", "the bundle for the query and $other")
        }
        return null
    }
}

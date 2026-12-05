package rego4k.fuzz

import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.full.stdlib
import rego4k.fuzz.budget.EvaluationBudget
import rego4k.fuzz.bundles.BundleArchives
import rego4k.fuzz.differential.OpaTarget
import rego4k.fuzz.engines.Opa
import rego4k.fuzz.engines.OpaEval
import rego4k.fuzz.formatter.FormatPrograms
import rego4k.fuzz.generation.Programs
import rego4k.fuzz.generation.indexes.IndexGenerator
import rego4k.fuzz.generation.changes.transformations
import rego4k.fuzz.partial.Soundness
import rego4k.fuzz.partial.partial
import rego4k.fuzz.rest.RestApi
import rego4k.fuzz.shaking.ManyEntrypoints
import rego4k.fuzz.shaking.ShakenResults
import rego4k.fuzz.shaking.ShakenResultsInOpa
import rego4k.fuzz.shaking.UnreachableCode
import rego4k.fuzz.signing.SignedDecisions
import rego4k.fuzz.suite.suiteCases
import rego4k.fuzz.threads.ConcurrentResults
import rego4k.fuzz.targets.Target
import rego4k.fuzz.x509.DamagedCertificates
import rego4k.re2.Re2Engine
import java.io.File
import kotlin.random.Random

/** All the targets of the fuzzer. Add a line for a new target. [tools] has what a target can need from the build. */
fun targets(tools: Tools): List<Target<*>> = with(tools) {
    listOf(
        OpaTarget("opa/programs", ENGINE, gateCount = 4500, builtins, { Opa(opa) }) { seed, index -> transformed(programs, seed, index) },
        OpaTarget("opa/programs-in-opa-eval", ENGINE, gateCount = 0, builtins, { OpaEval(opa) }) { seed, index ->
            transformed(programs, seed, index).map { it.copy(case = it.case.copy(name = it.name + "-in-opa-eval")) }
        },
        OpaTarget("opa/index", ENGINE, gateCount = 0, builtins, { Opa(opa) }) { seed, index -> listOf(indexed(seed, index)) },
        OpaTarget("opa/suite", ENGINE, gateCount = 0, builtins, { OpaEval(opa) }, seeded = false) { _, index -> listOfNotNull(suite.getOrNull(index)) },
        ShakenResults(programs),
        ShakenResultsInOpa(programs, opa),
        UnreachableCode(programs),
        ManyEntrypoints(programs),
        Soundness(programs, opa),
        OpaTarget("partial/forms", listOf("rego4k.partial"), gateCount = 1000, builtins, { OpaEval(opa) }) { seed, index ->
            listOf(PolicyCase.of("g$seed-$index/forms", programs.partial(seed, index)))
        },
        SignedDecisions(),
        BundleArchives(opa),
        EvaluationBudget(),
        ConcurrentResults(programs),
        RestApi(opa),
        FormatPrograms(programs, opa),
        DamagedCertificates(opa),
    )
}

/** What a target can need from the build: the [opa] binary, the conformance suite in [opaTests], and the generated [programs]. */
class Tools(val opa: File, private val opaTests: File, slow: Boolean) {
    val programs = Programs.of(opa, slow)

    /** The names of the builtins that the generated programs call. */
    val builtins = programs.builtins.map { it.name }.toSet()

    /** The mutated cases of the conformance suite. */
    val suite by lazy { suiteCases(opaTests, Rego(Builtins.stdlib(Re2Engine))).map { PolicyCase(it, null) } }
}

/** The packages of rego4k that each evaluation of a query uses. */
private val ENGINE = listOf("rego4k.parser", "rego4k.compiler", "rego4k.evaluator", "rego4k.values", "rego4k.stdlib")

/** The program at the [index] of the [seed] after each of its [transformations]. */
fun transformed(programs: Programs, seed: Long, index: Int): List<PolicyCase> {
    val program = programs.program(seed, index)
    return transformations.mapNotNull { (name, transform) -> transform(program)?.let { PolicyCase.of("g$seed-$index/$name", it) } }
}

/** The program of the rule index at the [index] of the [seed] (see [IndexGenerator]). */
private fun indexed(seed: Long, index: Int) = PolicyCase.of("i$seed-$index", IndexGenerator(Random(seed * 1_000_003 + index)).program())

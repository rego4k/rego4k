package rego4k.fuzz.shaking

import rego4k.bundles.Bundle
import rego4k.errors.RegoException
import rego4k.fuzz.FuzzCase
import rego4k.fuzz.engines.REGO
import rego4k.fuzz.generation.Program
import rego4k.fuzz.generation.Programs
import rego4k.fuzz.generation.changes.transformations
import rego4k.fuzz.targets.Verdict

/**
 * The program at the [index] of the [seed], with its query in the rule `data.p.q` (the transformation `in-rule`). The
 * query of the new program reads this rule, so the entrypoint [ENTRYPOINT] reaches all that the query uses.
 */
fun Programs.withEntrypoint(seed: Long, index: Int): Program = transformations.getValue("in-rule")(program(seed, index))!!

/** The entrypoint of a program of [withEntrypoint]. */
const val ENTRYPOINT = "${Program.PACKAGE}/q"

/** The modules and the base data of this case as a bundle. If the bundle does not compile, the result is null. */
fun FuzzCase.bundle(): Bundle? {
    val files = modules.mapIndexed { i, text -> "m$i.rego" to text } + ("data.json" to data)
    val bundle = Bundle.of(files.map { (path, text) -> path to text.toByteArray() })
    return try {
        bundle.also { it.compile(REGO) }
    } catch (_: RegoException) {
        null
    }
}

/** This case with the modules and the base data of the [bundle]. The bundle has one data file at most. */
fun FuzzCase.on(bundle: Bundle): FuzzCase =
    copy(modules = bundle.modules.values.map { it.source }, data = bundle.dataFiles.values.flatten().singleOrNull()?.text ?: "{}")

/** The verdict on a case whose [bundle] is null. */
val DOES_NOT_COMPILE = Verdict.Skipped("the program does not compile")

/** The packages that the targets of tree shaking examine. */
val SHAKING = listOf("rego4k.bundles.shaking")

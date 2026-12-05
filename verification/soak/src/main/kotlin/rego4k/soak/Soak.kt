package rego4k.soak

import java.io.File

/**
 * The soak run: fuzzing and mutation testing for a number of hours, with a report. See `verification/soak/README.md`.
 * Arguments: the opa binary, the directory of the conformance suite, the state directory, and these flags:
 * - `--hours=H` (default 48): the time of the whole run, across all its stops.
 * - `--targets=REGEX`: only the targets of the fuzzer whose name has a match, and only the batches of PIT with the packages that
 *   these targets examine. By default, all the targets and all the batches.
 * - `--seconds=N` (default [SECONDS]): the time of each target in a round of fuzzing.
 * - `--mutation-targets=FILE`: the modules that PIT can mutate. The task `mutationTargets` writes this file.
 * - `--mutate=REGEX`: only the batches whose name (for example `core/rego4k.values`) has a match of REGEX.
 * - `--dry-run`: print the plan, and run nothing.
 */
fun main(argv: Array<String>) {
    val flags = argv.drop(3).associate { it.removePrefix("--").substringBefore('=') to it.substringAfter('=') }
    val settings = Settings(
        opa = File(argv[0]), opaTests = File(argv[1]), state = File(argv[2]).absoluteFile,
        hours = flags["hours"]?.toDouble() ?: 48.0, targets = flags["targets"]?.let(::Regex), seconds = flags["seconds"]?.toInt() ?: SECONDS,
        mutationTargets = File(flags.getValue("mutation-targets")), mutate = flags["mutate"]?.let(::Regex),
    )
    require(settings.opa.canExecute()) { "${settings.opa} is not executable. Run ./gradlew fetchOpa, or set OPA_BIN." }
    val run = Run(settings)
    if ("dry-run" in flags) print(run.plan()) else run.start()
}

/** The arguments of [main]. */
data class Settings(
    val opa: File, val opaTests: File, val state: File, val hours: Double, val targets: Regex?, val seconds: Int, val mutationTargets: File, val mutate: Regex?,
)

/** The time of each target in a round, in seconds. A stop of the run loses at most one round. */
const val SECONDS = 60

package rego4k.soak

import java.io.File

/**
 * The soak run: fuzzing and mutation testing for a number of hours, with a report. See `verification/soak/README.md`.
 * Arguments: the opa binary, the directory of the conformance suite, the state directory, and these flags:
 * - `--hours=H` (default 48): the time of the whole run, across all its stops.
 * - `--targets=FILE`: the targets of PIT. The task `mutationTargets` writes this file.
 * - `--gate=FILE`: the known differences of the fuzz gate.
 * - `--programs=N` (default [PROGRAMS]): the generated programs of each round of fuzzing.
 * - `--mutate=REGEX`: only the batches whose name (for example `core/rego4k.values`) has a match of REGEX.
 * - `--dry-run`: print the plan, and run nothing.
 */
fun main(argv: Array<String>) {
    val flags = argv.drop(3).associate { it.removePrefix("--").substringBefore('=') to it.substringAfter('=') }
    val settings = Settings(
        opa = File(argv[0]), opaTests = File(argv[1]), state = File(argv[2]).absoluteFile,
        hours = flags["hours"]?.toDouble() ?: 48.0, targets = File(flags.getValue("targets")), gate = File(flags.getValue("gate")),
        programs = flags["programs"]?.toInt() ?: PROGRAMS, mutate = flags["mutate"]?.let(::Regex),
    )
    require(settings.opa.canExecute()) { "${settings.opa} is not executable. Run ./gradlew fetchOpa, or set OPA_BIN." }
    val run = Run(settings)
    if ("dry-run" in flags) print(run.plan()) else run.start()
}

/** The arguments of [main]. */
data class Settings(
    val opa: File, val opaTests: File, val state: File, val hours: Double, val targets: File, val gate: File,
    val programs: Int, val mutate: Regex?,
)

/** The generated programs of a round. A round of 5000 programs has about 28000 cases, and takes some minutes. */
const val PROGRAMS = 5000

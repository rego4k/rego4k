package rego4k.fuzz

import rego4k.fuzz.records.FuzzSection
import rego4k.fuzz.records.Machine
import rego4k.fuzz.records.Records
import rego4k.fuzz.records.Report
import rego4k.fuzz.records.RunFacts
import rego4k.fuzz.rounds.Gate
import rego4k.fuzz.rounds.Indexes
import java.io.File
import kotlin.system.exitProcess
import kotlin.time.Duration.Companion.seconds

/**
 * Runs the fuzzer. See `verification/fuzz/README.md`. Arguments: the opa binary, the directory of the conformance suite,
 * the directory of the records, and these flags:
 * - `--targets=REGEX`: only the targets whose name has a match, for example `shaking`. By default, all the targets.
 * - `--seed=N` (default 1), and `--count=N` (default 1000): the indexes 0 to N - 1 of the seed, for each target.
 * - `--case=N`: only the index N, to examine a finding again. The fuzzer prints each reproduction.
 * - `--seconds=N`: examine each target for N seconds, in place of `--count`.
 * - `--workers=N`: the number of threads. Each thread has its own examiner, for example with a server of OPA.
 * - `--slow`: also generate the regex and glob patterns that take exponential time in a backtracking engine.
 * - `--gate=FILE`: the fuzz gate, with the known differences in FILE. With `--update`, it writes FILE again. See [Gate].
 * - `--keys`: add the keys of the known differences of the gate to the records, so that they are not findings.
 * - `--continue`: add to the records of an earlier run, and write no report. The soak run uses it.
 * - `--title=TITLE` (default `Fuzz run`): the title of the report `report.md`.
 */
fun main(argv: Array<String>) {
    if (!fuzz(argv)) exitProcess(1)
}

/** Runs the fuzzer with the arguments of [main]. Returns false if the fuzz gate fails. */
fun fuzz(argv: Array<String>): Boolean {
    val flags = argv.drop(3).associate { it.removePrefix("--").substringBefore('=') to it.substringAfter('=') }
    val opa = File(argv[0])
    require(opa.canExecute()) { "$opa is not executable. Run ./gradlew fetchOpa, or set OPA_BIN." }
    val selected = flags["targets"]?.let(::Regex)
    val targets = targets(Tools(opa, File(argv[1]), slow = "slow" in flags)).filter { selected?.containsMatchIn(it.name) ?: true }
    require(targets.isNotEmpty()) { "no target has the name $selected" }
    val fuzzer = Fuzzer(targets, flags["workers"]?.toInt() ?: (Machine.processors / 2).coerceIn(1, 8))
    flags["gate"]?.let { known -> return fuzzer.gate(Gate(File(known)), update = "update" in flags, complete = selected == null) }

    val directory = File(argv[2])
    val continued = "continue" in flags
    if (!continued) directory.deleteRecursively()
    val facts = RunFacts.current(opa)
    val records = Records(directory)
    val case = flags["case"]?.toInt()
    if ("keys" in flags) {
        records.knownKeys = fuzzer.keys()
    } else {
        val indexes = when {
            case != null -> Indexes(case, 1)
            "seconds" in flags -> Indexes(time = flags.getValue("seconds").toInt().seconds)
            else -> Indexes(count = flags["count"]?.toInt() ?: 1000)
        }
        fuzzer.run(flags["seed"]?.toLong() ?: 1, indexes, records, print = case != null)
    }
    if (!continued) {
        facts.write(directory)
        val section = FuzzSection(records, targets.map { it.name })
        val report = Report(flags["title"] ?: "Fuzz run", "complete", facts, FuzzSection.time(records), listOf(section))
        report.write(File(directory, "report.md"))
        println("${report.result}. The report: ${File(directory, "report.md")}")
    }
    return true
}

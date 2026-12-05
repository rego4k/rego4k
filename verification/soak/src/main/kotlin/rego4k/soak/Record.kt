package rego4k.soak

import rego4k.fuzz.records.FuzzSection
import rego4k.fuzz.records.History
import rego4k.fuzz.records.Report
import rego4k.fuzz.records.RunFacts
import rego4k.soak.batches.MutationSection
import java.io.File
import java.time.Duration

/**
 * Adds the report of a run to the history in `verification/reports`. Arguments: the directory of the run (of `fuzz`,
 * `fuzzNightly` or `soak`), the directory of the history, and these flags:
 * - `--title=TITLE`: the name of the run, for example `Nightly run`.
 * - `--only-news`: add the report only if it is news (see [History.isNews]). Thus a nightly run commits a report only if
 *   the set of the targets with findings changed.
 *
 * The report has the mutation tests if the run has them. The status is the status of the last report of the run.
 */
fun main(argv: Array<String>) {
    val run = File(argv[0])
    val flags = argv.drop(2).associate { it.removePrefix("--").substringBefore('=') to it.substringAfter('=') }
    val state = State(run)
    val soak = File(run, "run.properties").isFile
    val time = if (soak) Duration.ofSeconds((state.seconds(Phase.FUZZING) + state.seconds(Phase.MUTATION)).toLong()) else FuzzSection.time(state.records)
    val sections = listOf(FuzzSection(state.records, emptyList())) +
        if (state.batches.file.isFile) listOf(MutationSection(run, state.batches.rows(), state.survivors.rows(), emptyList())) else emptyList()
    val status = File(run, "report.md").takeIf { it.isFile }?.readLines()?.firstOrNull { it.startsWith("| Status |") }?.split('|')?.get(2)?.trim() ?: "complete"
    val report = Report(flags["title"] ?: "Fuzz run", status, RunFacts.read(run), time, sections)
    val history = History(File(argv[1]))
    if ("only-news" in flags && !history.isNews(report)) {
        return println("The report is not news: the same targets have findings as in the last report with the title ${report.title}.")
    }
    println("Added the report ${history.add(report)}: ${report.result}.")
}

package rego4k.soak

import rego4k.soak.batches.Batch
import rego4k.soak.batches.directory
import rego4k.soak.rounds.Finding
import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * The report of a soak run, `report.md` in the state directory. The run writes it again after each round and each
 * batch, from the [state]. [batches] are all the batches of PIT of the run.
 */
class Report(private val state: State, private val schedule: Schedule, private val batches: List<Batch>) {
    /** Writes the report with the [status] of the run, for example `running` or `complete`. */
    fun write(status: String) = state.report.writeText(buildString {
        val rounds = state.rounds.rows()
        val findings = state.findings.rows().map(Finding::of)
        val ended = state.batches.rows()
        val fuzzed = state.seconds(Phase.FUZZING)
        val mutated = state.seconds(Phase.MUTATION)
        fun sum(rows: List<List<String>>, column: Int) = rows.sumOf { it[column].toLongOrNull() ?: 0 }
        val done = ended.filter { it[2] == "done" }.map { it[0] }.toSet()
        val failed = ended.filter { it[2] != "done" }.associate { it[0] to it[2] }
        appendLine("# The soak run")
        appendLine()
        appendLine("Status: **$status**. Updated: ${Instant.now().truncatedTo(ChronoUnit.SECONDS)}. See `verification/soak/README.md`.")
        appendLine()
        appendLine("## Summary")
        appendLine()
        appendLine("- Time: ${hours(fuzzed + mutated)} h of ${hours(schedule.totalSeconds)} h. Fuzzing: ${hours(fuzzed)} h (the first ${hours(schedule.fuzzSeconds)} h). PIT: ${hours(mutated)} h.")
        appendLine("- Fuzzing: ${rounds.size} rounds, ${sum(rounds, 5)} comparisons, ${sum(rounds, 6)} differences. " +
            "**${findings.size} new differences from OPA** (keys that the fuzz gate does not know). ${state.known.rows().size} keys of known differences.")
        appendLine("- PIT: ${done.size} of ${batches.size} batches done (${ended.count { it[2] == "done" }} packages), ${failed.size} failed. " +
            "Killed ${sum(ended, 5)}, **survived ${sum(ended, 6)}**, no coverage ${sum(ended, 7)}, timed out ${sum(ended, 8)}, run errors ${sum(ended, 9)}.")
        appendLine("- Machine now: ${Resources.processors} processors, load ${"%.1f".format(Resources.loadAverage())}, " +
            "${Resources.gigabytes(Resources.availableMemory())} GB of memory free. The state directory uses ${Resources.gigabytes(state.directory.walk().sumOf { it.length() })} GB of disk.")
        appendLine()
        appendLine("## New differences from OPA")
        appendLine()
        appendLine("Each file has the shrunk case in the format of the conformance suite, with the outcome of OPA as the expectation.")
        appendLine("A case `g<seed>-<n>/<transformation>` comes again with `./gradlew fuzz -Pseed=<seed> -Pcase=<n>`. The keys that come most often are first.")
        appendLine()
        table(listOf("id", "key", "engine", "transformation", "case", "round", "seen", "reproduction"),
            findings.sortedByDescending { it.seen }.map { listOf(it.id, "`${it.key}`", it.oracle, it.transformation, "`${it.case}`", it.round, it.seen, "[${it.file}](${it.file})") })
        appendLine("## Rounds of fuzzing")
        appendLine()
        table(state.rounds.header, rounds)
        appendLine("## Mutation testing")
        appendLine()
        appendLine("A batch has one or more packages, or a part of a large package. Each row is a package of a batch.")
        appendLine()
        table(state.batches.header + "report", ended.map { row -> row + "[index.html](${directory(row[0])}/index.html)" })
        val pending = batches.map { it.id } - ended.map { it[0] }.toSet()
        appendLine("${pending.size} batches are not done${if (pending.isEmpty()) "." else ": " + pending.take(20).joinToString(", ") { "`$it`" } + if (pending.size > 20) ", ..." else ""}")
        appendLine()
        if (failed.isNotEmpty()) {
            appendLine("### Failed batches")
            appendLine()
            for ((batch, status) in failed) {
                val log = File(state.directory, "${directory(batch)}/pit.log")
                val error = if (log.isFile) log.readLines().firstOrNull { ERROR.containsMatchIn(it) }?.trim() ?: "" else "no log"
                appendLine("- `$batch`: $status. `$error` See [pit.log](${directory(batch)}/pit.log).")
            }
            appendLine()
        }
        appendLine("### Surviving mutants")
        appendLine()
        for ((batch, mutants) in state.survivors.rows().groupBy { it[0] }) {
            appendLine("- `$batch`")
            mutants.forEach { appendLine("  - `${it[1]}` line ${it[2]}: ${it[3]}: ${it[4]}") }
        }
    })

    private fun StringBuilder.table(header: List<String>, rows: List<List<Any>>) {
        appendLine(header.joinToString(" | ", "| ", " |"))
        appendLine(header.joinToString(" | ", "| ", " |") { "---" })
        rows.forEach { row -> appendLine(row.joinToString(" | ", "| ", " |") { it.toString().replace("|", "\\|") }) }
        appendLine()
    }

    private companion object {
        /** A line of the log of PIT that tells why it failed. */
        val ERROR = Regex("Exception|Error|FAIL")
    }
}

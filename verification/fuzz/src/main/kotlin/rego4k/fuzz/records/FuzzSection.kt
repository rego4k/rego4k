package rego4k.fuzz.records

import rego4k.fuzz.rounds.command
import java.io.File
import java.time.Duration

/**
 * The results of the fuzzer in a report: a table of the targets, the cases that each target skipped, and each finding with
 * its smallest reproduction and the command that runs it again. [targets] are the names of the targets of the run.
 * A long run has many findings. The report shows the [SHOWN] that came most often, and the directory of the run has all.
 */
class FuzzSection(private val records: Records, targets: List<String>) : Section {
    private val rounds = records.rounds.rows()
    private val findings = records.findings.sortedWith(compareBy({ -it.seen }, { it.id }))
    private val totals = (targets + rounds.filter { it["status"] == Records.DONE }.map { it.getValue("target") }).distinct().map { name -> Total(name, rounds.filter { it["target"] == name }, findings.count { it.target == name }) }

    override val result = "${findings.size} findings in ${totals.sumOf { it.cases }} cases of ${totals.count { it.cases > 0 }} targets"
    override val affected = findings.map { it.target }.toSortedSet()

    override val problems = totals.filter { it.cases == 0L }.map { "The target `${it.name}` examined no case." } +
        totals.filter { it.cases > 0 && it.skippedCases == it.cases }.map { "The target `${it.name}` skipped all its cases." } +
        rounds.filter { it["status"] != Records.DONE }.map { "Round ${it["round"]} (`${it["target"]}`, seed ${it["seed"]}): ${it["status"]}." }

    override val text = buildString {
        appendLine("## Targets\n")
        appendLine("A target is a property of rego4k that must hold for each case. A skipped case cannot show if the property holds.\n")
        append(table(listOf("target", "rounds", "cases", "cases per second", "skipped", "broken", "findings"), totals.map {
            listOf("`${it.name}`", it.rounds.size, it.cases, if (it.seconds == 0L) "" else it.cases / it.seconds, percent(it.skippedCases, it.cases), it.broken, it.findings)
        }))
        val skipped = totals.filter { it.skipped.isNotEmpty() }
        if (skipped.isNotEmpty()) appendLine("The reasons for the skipped cases:\n")
        skipped.forEach { t -> appendLine("- `${t.name}`: " + t.skipped.entries.sortedByDescending { it.value }.take(REASONS).joinToString("; ") { (reason, n) -> "$reason (${percent(n, t.cases)})" }) }
        appendLine("\n## Findings\n")
        if (findings.isEmpty()) appendLine("No findings.")
        if (findings.size > SHOWN) appendLine("The run has ${findings.size} findings. These are the $SHOWN that came most often.\n")
        findings.take(SHOWN).forEach { append(it.text()) }
    }

    private fun Finding.text(): String {
        val reproduction = File(records.directory, file).takeIf { it.isFile }?.readText()?.trimEnd().orEmpty()
        val shown = if (reproduction.length <= REPRODUCTION) reproduction else reproduction.take(REPRODUCTION) + "\n# ... The command gives the complete case."
        val again = index.toIntOrNull()?.let { "To examine it again: `${command(target, seed.toLong(), it)}`. " }.orEmpty()
        return "### $id. `${key.substringAfter("$target | ")}`\n\n`$target`, case `$case`. Seen in $seen rounds. $again\n\n````yaml\n$shown\n````\n\n"
    }

    /** The sums of the rounds of one target. */
    private class Total(val name: String, val rounds: List<Map<String, String>>, val findings: Int) {
        val cases = sum("cases")
        val broken = sum("broken")
        val seconds = sum("seconds")
        val skipped = rounds.flatMap { it.getValue("skipped").split("; ") }.filter { it.isNotEmpty() }
            .groupingBy { it.substringAfter(' ') }.fold(0L) { n, s -> n + s.substringBefore(' ').toLong() }
        val skippedCases = skipped.values.sum()

        private fun sum(column: String) = rounds.sumOf { it.getValue(column).toLongOrNull() ?: 0 }
    }

    companion object {
        /** The time of all the rounds of the [records]. */
        fun time(records: Records): Duration = Duration.ofSeconds(records.rounds.rows().sumOf { it.getValue("seconds").toLongOrNull() ?: 0 })

        private const val SHOWN = 30
        private const val REASONS = 8
        private const val REPRODUCTION = 3000
    }
}

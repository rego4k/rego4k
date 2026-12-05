package rego4k.soak.batches

import rego4k.fuzz.records.Section
import rego4k.fuzz.records.percent
import rego4k.fuzz.records.table
import java.io.File

/**
 * The results of PIT in a report: the score of each package, and the surviving mutants with their lines. [rows] are the rows of
 * the batches that ended, and [survivors] are the surviving mutants, as the state of a run has them. [batches] are all the batches
 * of the run. The [directory] has the logs of PIT.
 */
class MutationSection(private val directory: File, rows: List<Map<String, String>>, survivors: List<Map<String, String>>, batches: List<Batch>) : Section {
    // The last try of a batch counts.
    private val packages = rows.associateBy { it["batch"] to it["package"] }.values
    private val done = packages.filter { it["status"] == "done" }
    private val failed = (packages - done.toSet()).distinctBy { it["batch"] }
    private val missing = batches.map { it.id } - packages.map { it.getValue("batch") }.toSet()

    private fun sum(rows: Collection<Map<String, String>>, vararg columns: String) = rows.sumOf { row -> columns.sumOf { row.getValue(it).toLongOrNull() ?: 0 } }

    override val result = "PIT killed ${score(done)} of ${sum(done, *MUTANTS)} mutants in ${done.size} packages"
    override val affected = emptySet<String>()
    override val problems = failed.map { "PIT, `${it["batch"]}`: ${it["status"]}. ${error(it.getValue("batch"))}" } +
        if (missing.isEmpty()) emptyList() else listOf("PIT did not start ${missing.size} of ${batches.size} batches: ${missing.take(SHOWN).joinToString(", ") { "`$it`" }}${if (missing.size > SHOWN) ", ..." else "."}")

    override val text = buildString {
        appendLine("## Mutation tests\n")
        appendLine("PIT changes the code (a mutant), and the tests must find the change. A mutant that times out is killed. The worst packages come first.\n")
        append(table(listOf("package", "killed", "mutants", "survived", "no coverage", "timed out", "run errors"), done.filter { sum(listOf(it), *MUTANTS) > 0 }.sortedBy { killed(listOf(it)) / sum(listOf(it), *MUTANTS) }.map {
            listOf("`${it["package"]}`", score(listOf(it)), sum(listOf(it), *MUTANTS), it.getValue("survived"), it.getValue("no coverage"), it.getValue("timed out"), it.getValue("run errors"))
        }))
        appendLine("### Surviving mutants\n")
        if (survivors.isEmpty()) appendLine("None.")
        for ((name, mutants) in survivors.groupBy { it.getValue("class") }.toSortedMap()) {
            appendLine("- `$name`: " + mutants.sortedBy { it.getValue("line").toInt() }.joinToString("; ") { "line ${it["line"]}, ${it.getValue("description")}" })
        }
    }

    private fun killed(rows: Collection<Map<String, String>>) = sum(rows, "killed", "timed out").toDouble()

    private fun score(rows: Collection<Map<String, String>>) = percent(killed(rows), sum(rows, *MUTANTS))

    /** The first error of the log of PIT for the [batch]. */
    private fun error(batch: String): String {
        val log = File(directory, "${directory(batch)}/pit.log").takeIf { it.isFile } ?: return "It has no log."
        return log.readLines().firstOrNull { ERROR.containsMatchIn(it) }?.let { "`${it.trim().take(200)}`" } ?: "The log has no error."
    }

    private companion object {
        val MUTANTS = arrayOf("killed", "survived", "no coverage", "timed out", "run errors")
        val ERROR = Regex("Exception|Error|FAIL")
        const val SHOWN = 20
    }
}

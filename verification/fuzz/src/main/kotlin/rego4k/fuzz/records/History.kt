package rego4k.fuzz.records

import java.io.File

/**
 * The committed reports in the [directory] (`verification/reports`): a file for each report, and the table of the runs in
 * `README.md`, the newest first. Git has the history, so the reports have no logs and no full lists of cases.
 */
class History(private val directory: File) {
    private val index = File(directory, "README.md")
    private val lines get() = index.readLines()

    /** Writes the [report] to a file, and adds its row to the table. A report with the same title and day replaces the earlier one. */
    fun add(report: Report): File {
        val day = report.facts.start.toString().substringBefore('T')
        val file = File(directory, "$day-${report.title.lowercase().replace(' ', '-')}.md")
        report.write(file)
        val row = table(COLUMNS, listOf(listOf(day, "[${report.title}](${file.name})", "`${report.facts.commit}`", hours(report.time), report.result, affected(report)))).lines()[2]
        val others = lines.filter { "](${file.name})" !in it }
        val top = others.indexOfFirst { it.startsWith("| ---") } + 1
        require(top > 0) { "$index has no table of the runs" }
        val rows = (others.drop(top).takeWhile { it.startsWith("|") } + row).sortedDescending()
        index.writeText((others.take(top) + rows + others.drop(top).dropWhile { it.startsWith("|") }).joinToString("\n").trimEnd() + "\n")
        return file
    }

    /**
     * True if the [report] is news: the last report with the same title has findings for other targets or packages, or there
     * is no such report. A nightly run has a new seed and other counts each night, so its counts are not news.
     */
    fun isNews(report: Report): Boolean {
        val last = lines.firstOrNull { "[${report.title}](" in it } ?: return true
        return last.removeSuffix("|").substringAfterLast(" | ").trim() != affected(report)
    }

    private fun affected(report: Report) = report.sections.flatMap { it.affected }.joinToString(", ") { "`$it`" }.ifEmpty { "none" }

    private companion object {
        val COLUMNS = listOf("date", "run", "commit", "time", "result", "findings in")
    }
}

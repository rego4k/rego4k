package rego4k.fuzz.records

import java.io.File
import java.time.Duration

/**
 * The report of a run, in Markdown for GitHub: a summary, then what did not run or failed, then the [sections]. [title] is
 * the name of the run, for example `Soak run`. [status] is `running`, `stopped` or `complete`, or the reason of a failure.
 */
class Report(val title: String, val status: String, val facts: RunFacts, val time: Duration, val sections: List<Section>) {
    /** One line with the results of all the sections. */
    val result get() = sections.joinToString(". ") { it.result }

    fun text(): String = buildString {
        appendLine("# $title, ${facts.start.toString().substringBefore('T')}\n")
        appendLine("**$result.**\n")
        append(table(listOf("", ""), listOf(
            listOf("Status", status), listOf("Commit", "`${facts.commit}`"), listOf("OPA", facts.opa), listOf("JDK", facts.jdk), listOf("Machine", facts.machine),
            listOf("Start", facts.start), listOf("Time", hours(time)),
        )))
        val problems = sections.flatMap { it.problems }
        appendLine("## What did not run or failed\n")
        appendLine(if (problems.isEmpty()) "Nothing." else problems.joinToString("\n") { "- $it" })
        sections.forEach { append("\n" + it.text) }
    }

    /** Writes the text to the [file]. */
    fun write(file: File) {
        file.absoluteFile.parentFile.mkdirs()
        file.writeText(text())
    }
}

/** A part of a [Report], for example the rounds of the fuzzer. */
interface Section {
    /** The result in some words, for example `3 findings in 12000 cases`. */
    val result: String

    /** Each thing that did not run or failed. */
    val problems: List<String>

    /** The names of the targets or of the packages that have a finding. If they change, the result of a nightly run is news. */
    val affected: Set<String>

    /** The Markdown text, with its headings. */
    val text: String
}

/** A Markdown table, with an empty line after it. */
fun table(columns: List<String>, rows: List<List<Any>>): String =
    (listOf(columns, columns.map { "---" }) + rows).joinToString("") { row -> row.joinToString(" | ", "| ", " |\n") { it.toString().replace("|", "\\|").replace("\n", " ") } } + "\n"

/** The [time] in hours with two decimals, or in minutes or seconds if it is short, for example `1.25 h` or `42 s`. */
fun hours(time: Duration): String = when {
    time >= Duration.ofHours(1) -> "%.2f h".format(time.toSeconds() / 3600.0)
    time >= Duration.ofMinutes(2) -> "${time.toMinutes()} min"
    else -> "${time.toSeconds()} s"
}

/** The [part] of [all] in percent, with one decimal. */
fun percent(part: Number, all: Number): String = if (all.toLong() == 0L) "0%" else "%.1f%%".format(100.0 * part.toDouble() / all.toDouble())

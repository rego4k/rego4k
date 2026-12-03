package rego4k.soak

import java.io.File
import java.util.Properties

/**
 * The state of a soak run in its [directory]. The run writes the state after each round and each batch. Thus after a
 * stop or a reboot, the same command continues the run. The directory holds these files:
 * - `run.properties`: the hours, the time of each phase so far, and the seed of a round that did not end.
 * - `rounds.tsv`, `findings.tsv` and `findings/`: the rounds of fuzzing, and the new differences with their reproductions.
 * - `known.tsv`: the keys of the known differences of the fuzz gate.
 * - `batches.tsv` and `survivors.tsv`: the packages of the batches of PIT that ended, and their surviving mutants.
 * - `rounds/<n>/`, `known/` and `mutation/<batch>/`: the outputs and the logs of each child process.
 * - `report.md`: the report so far.
 * - `STOP`: if this file exists, the run stops.
 */
class State(val directory: File) {
    private val runFile = File(directory, "run.properties")
    private val properties = Properties().apply { if (runFile.isFile) runFile.reader().use { load(it) } }
    val rounds = Table(File(directory, "rounds.tsv"), listOf("round", "mode", "seed", "status", "seconds", "cases", "differences", "samples", "new", "load", "free GB"))
    val findings = Table(File(directory, "findings.tsv"), listOf("id", "key", "engine", "seed", "case", "transformation", "round", "seen", "file"))
    val known = Table(File(directory, "known.tsv"), listOf("key"))
    val batches = Table(File(directory, "batches.tsv"), listOf("batch", "package", "status", "threads", "seconds", "killed", "survived", "no coverage", "timed out", "run errors", "load", "free GB"))
    val survivors = Table(File(directory, "survivors.tsv"), listOf("batch", "class", "line", "mutator", "description"))
    val stopFile = File(directory, "STOP")
    val report = File(directory, "report.md")

    /** The time of each phase so far, in seconds, across all the starts of the run. */
    fun seconds(phase: Phase) = properties.getProperty("${phase.key}.seconds")?.toDouble() ?: 0.0

    fun addSeconds(phase: Phase, seconds: Double) = set("${phase.key}.seconds", (seconds(phase) + seconds).toString())

    /** The seed of the round that started but did not end, or null. The next round uses it again. */
    var pendingSeed: Long?
        get() = properties.getProperty("pendingSeed")?.toLong()
        set(value) = set("pendingSeed", value?.toString())

    /** The time of the whole run, in hours. The last start gives it. */
    var hours: Double
        get() = properties.getProperty("hours")?.toDouble() ?: 0.0
        set(value) = set("hours", value.toString())

    private fun set(key: String, value: String?) {
        if (value == null) properties.remove(key) else properties.setProperty(key, value)
        directory.mkdirs()
        runFile.writer().use { properties.store(it, "The progress of the soak run. Delete this directory to start a new run.") }
    }
}

/** A file of tab-separated values with a [header] line. Each row has one value for each column of the header. */
class Table(val file: File, val header: List<String>) {
    fun rows(): List<List<String>> = if (!file.isFile) emptyList() else file.readLines().drop(1).filter { it.isNotEmpty() }.map { it.split('\t') }

    fun append(row: List<Any>) {
        require(row.size == header.size) { "a row of ${file.name} needs ${header.size} values: $row" }
        file.parentFile.mkdirs()
        if (!file.isFile) file.writeText(line(header))
        file.appendText(line(row))
    }

    fun write(rows: List<List<Any>>) {
        file.parentFile.mkdirs()
        file.writeText(line(header) + rows.joinToString("") { line(it) })
    }

    private fun line(values: List<Any>) = values.joinToString("\t") { it.toString().replace(Regex("[\t\n\r]"), " ") } + "\n"
}

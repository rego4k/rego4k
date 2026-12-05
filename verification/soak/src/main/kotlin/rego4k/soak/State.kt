package rego4k.soak

import rego4k.fuzz.records.Records
import rego4k.fuzz.records.RunFacts
import rego4k.fuzz.records.Table
import java.io.File
import java.util.Properties

/**
 * The state of a soak run in its [directory]. The run writes the state after each round and each batch. Thus after a
 * stop or a reboot, the same command continues the run. Next to the files of the [records] of the fuzzer, the directory holds:
 * - `run.properties`: the time of each phase so far, and the seed of a round that did not end.
 * - `batches.tsv` and `survivors.tsv`: the packages of the batches of PIT that ended, and their surviving mutants.
 * - `logs/` and `mutation/<batch>/`: the outputs of the child processes.
 * - `report.md`: the report so far.
 * - `STOP`: if this file exists, the run stops.
 */
class State(val directory: File) {
    private val runFile = File(directory, "run.properties")
    private val properties = Properties().apply { if (runFile.isFile) runFile.reader().use { load(it) } }
    val records = Records(directory)
    val batches = Table(File(directory, "batches.tsv"), listOf("batch", "package", "status", "threads", "seconds", "killed", "survived", "no coverage", "timed out", "run errors", "load", "free GB"))
    val survivors = Table(File(directory, "survivors.tsv"), listOf("batch", "class", "line", "mutator", "description"))
    val stopFile = File(directory, "STOP")
    val report = File(directory, "report.md")

    /** The facts of the first start of the run. At the first start, it writes the facts of this process. */
    fun facts(opa: File): RunFacts = if (RunFacts.exists(directory)) RunFacts.read(directory) else RunFacts.current(opa).also { it.write(directory) }

    /** The time of each phase so far, in seconds, across all the starts of the run. */
    fun seconds(phase: Phase) = properties.getProperty("${phase.key}.seconds")?.toDouble() ?: 0.0

    fun addSeconds(phase: Phase, seconds: Double) = set("${phase.key}.seconds", (seconds(phase) + seconds).toString())

    /** The seed of the round that started but did not end, or null. The next round uses it again. */
    var pendingSeed: Long?
        get() = properties.getProperty("pendingSeed")?.toLong()
        set(value) = set("pendingSeed", value?.toString())

    /** True if the run examined the targets whose cases do not depend on a seed. */
    var fixedTargetsDone: Boolean
        get() = properties.getProperty("fixedTargetsDone") == "true"
        set(value) = set("fixedTargetsDone", value.toString())

    private fun set(key: String, value: String?) {
        if (value == null) properties.remove(key) else properties.setProperty(key, value)
        directory.mkdirs()
        runFile.writer().use { properties.store(it, "The progress of the soak run. Delete this directory to start a new run.") }
    }
}

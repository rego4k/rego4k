package rego4k.fuzz.records

import rego4k.fuzz.rounds.Round
import rego4k.fuzz.rounds.Sample
import java.io.File

/**
 * The records of a run in its [directory]: each round of a target, and each finding with its reproduction. The fuzzer
 * writes them after each round, so a run can stop and continue. The directory holds these files:
 * - `rounds.tsv`: the rounds, with the number of cases.
 * - `findings.tsv` and `findings/<id>.yaml`: the findings (see [Finding]) and their smallest reproductions.
 * - `known.tsv`: the keys that are not findings, because the fuzz gate knows them.
 */
class Records(val directory: File) {
    val rounds = Table(File(directory, "rounds.tsv"), listOf("round", "target", "seed", "status", "seconds", "cases", "broken", "new", "skipped", "load", "free GB"))
    private val findingsTable = Table(File(directory, "findings.tsv"), listOf("id", "key", "target", "seed", "case", "index", "round", "seen", "file"))
    private val known = Table(File(directory, "known.tsv"), listOf("key"))

    val findings: List<Finding> get() = findingsTable.rows().map(Finding::of)

    /** The keys of the differences that the fuzz gate knows. Null if no run found them yet. */
    var knownKeys: Set<String>?
        get() = known.rows().map { it.getValue("key") }.toSet().takeIf { known.file.isFile }
        set(keys) = known.write(keys.orEmpty().sorted().map { listOf(it) })

    /** Adds the [round], and its [samples] to the findings. [load] and [freeMemory] are of the machine at its start. */
    fun add(round: Round<*>, samples: List<Sample>, load: String, freeMemory: String) {
        val number = rounds.rows().size + 1
        val before = findings
        val after = merged(before, samples, knownKeys.orEmpty(), number)
        for ((finding, sample) in after.mapNotNull { f -> samples.find { it.findingKey == f.key }?.let { f to it } }.filter { it.first.round == number }) {
            File(directory, finding.file).apply { parentFile.mkdirs() }.writeText(sample.reproduction)
        }
        findingsTable.write(after.map { it.values })
        rounds.append(listOf(
            number, round.target.name, round.seed, DONE, "%.0f".format(round.time.inWholeMilliseconds / 1000.0), round.examined, round.broken.size,
            after.size - before.size, round.skipped.entries.sortedByDescending { it.value }.joinToString("; ") { "${it.value} ${it.key}" }, load, freeMemory,
        ))
    }

    companion object {
        const val DONE = "done"
    }
}

/**
 * A fault that the fuzz gate does not know: a new [key]. The [target], the [seed], the [case] and the [index] are those of
 * the first sample, in the round [round]. [seen] is the number of samples with the key in all the rounds.
 */
data class Finding(
    val id: Int, val key: String, val target: String, val seed: String, val case: String, val index: String, val round: Int, val seen: Int,
) {
    /** The smallest reproduction, in the directory of the run. */
    val file get() = "findings/$id.yaml"
    val values get() = listOf(id, key, target, seed, case, index, round, seen, file)

    companion object {
        fun of(row: Map<String, String>) = Finding(
            row.getValue("id").toInt(), row.getValue("key"), row.getValue("target"), row.getValue("seed"), row.getValue("case"), row.getValue("index"),
            row.getValue("round").toInt(), row.getValue("seen").toInt(),
        )
    }
}

/** The key of the finding of a sample. The keys of two targets are never equal. A table holds it, so it has no tab. */
val Sample.findingKey get() = "$target | $key".replace(Regex("[\t\n\r]"), " ")

/**
 * Adds the [samples] of the round [round] to the [findings]. A sample with a [known] key is not a finding. A sample with
 * the key of a finding adds one to [Finding.seen]. A sample with another key is a new finding, after the old ones.
 */
fun merged(findings: List<Finding>, samples: List<Sample>, known: Set<String>, round: Int): List<Finding> {
    val byKey = LinkedHashMap(findings.associateBy { it.key })
    for (s in samples) {
        val key = s.findingKey
        if (key in known) continue
        byKey[key] = byKey[key]?.let { it.copy(seen = it.seen + 1) }
            ?: Finding(byKey.size + 1, key, s.target, s.seed.toString(), s.case, s.index.toString(), round, 1)
    }
    return byKey.values.toList()
}

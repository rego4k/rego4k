package rego4k.soak.rounds

/**
 * A difference from OPA that the fuzz gate does not know: a new key (see [key]). The [seed], the [case] and the
 * [transformation] are those of the first sample, in the round [round]. [seen] is the number of samples with the key in all
 * the rounds. The file `findings/<id>.yaml` in the state directory holds the shrunk reproduction.
 */
data class Finding(val id: Int, val key: String, val oracle: String, val seed: String, val case: String, val transformation: String, val round: Int, val seen: Int) {
    val file get() = "findings/$id.yaml"
    val columns get() = listOf(id, key, oracle, seed, case, transformation, round, seen, file)

    companion object {
        fun of(columns: List<String>) = Finding(columns[0].toInt(), columns[1], columns[2], columns[3], columns[4], columns[5], columns[6].toInt(), columns[7].toInt())
    }
}

/**
 * Adds the [samples] of the round [round] with the [seed] to the [findings]. A sample with a [known] key is not a
 * finding. A sample with the key of a finding adds one to [Finding.seen]. A sample with another key is a new finding.
 * Returns the old findings, then the new ones.
 */
fun findings(findings: List<Finding>, samples: List<Sample>, known: Set<String>, round: Int, seed: String): List<Finding> {
    val byKey = findings.associateBy { it.key }.toMutableMap()
    for (s in samples.filter { it.key !in known }) {
        byKey[s.key] = byKey[s.key]?.let { it.copy(seen = it.seen + 1) } ?: Finding(byKey.size + 1, s.key, s.oracle, seed, s.case, s.transformation, round, 1)
    }
    return byKey.values.sortedBy { it.id }
}

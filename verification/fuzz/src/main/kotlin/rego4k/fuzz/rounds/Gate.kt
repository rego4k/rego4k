package rego4k.fuzz.rounds

import java.io.File
import java.security.MessageDigest

/**
 * The fuzz gate. It examines a fixed set of cases of each target, and compares the broken cases with the [known] list.
 * Each line of the list is `<case name>\t<kind>\t<digest>`, for example:
 * ```
 * g1-417/reversed	OPA_ERROR	3f9a0c51d2e4
 * ```
 * The digest is a hash of all that the property compares. Thus the gate also sees a known difference whose values or
 * error change. The gate fails for these changes:
 * - a new difference, because it is a regression,
 * - a known difference with a different kind or digest, because the change can be a regression,
 * - a known difference that is gone, so that the list stays correct. After a fix, [update] writes the list again.
 */
class Gate(private val known: File) {
    private val expected = known.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.associateBy { it.substringBefore('\t') }

    /** Writes the list again, from the [rounds] of all the targets. */
    fun update(rounds: List<Round<*>>) {
        val lines = rounds.flatMap { it.lines().values }.sorted()
        known.writeText(HEADER + lines.joinToString("") { "$it\n" })
        println("fuzz gate: wrote ${lines.size} known differences to $known")
    }

    /**
     * Returns true if the [rounds] have the known differences, and no others. It prints each change. If the [rounds] are
     * [complete], they have all the targets, so a known difference that they do not have is gone.
     */
    fun passes(rounds: List<Round<*>>, complete: Boolean): Boolean {
        val lines = rounds.map { it.lines() }.fold(emptyMap<String, String>()) { all, l -> all + l }
        val commands = rounds.flatMap { r -> r.broken.map { it.case.name to command(r.target.name, r.seed, it.index) } }.toMap()
        val added = (lines.keys - expected.keys).sorted()
        val changed = lines.keys.filter { it in expected && lines[it] != expected[it] }.sorted()
        val gone = if (complete) (expected.keys - lines.keys).sorted() else emptyList()
        if (added.isNotEmpty()) {
            println("fuzz gate: ${added.size} new differences. This is a regression:")
            added.forEach { println("  ${lines[it]}   ($it: ${commands[it]})") }
        }
        if (changed.isNotEmpty()) {
            println("fuzz gate: ${changed.size} known differences have a different outcome. Examine them:")
            changed.forEach { println("  ${expected[it]} -> ${lines[it]}   ($it: ${commands[it]})") }
        }
        if (gone.isNotEmpty()) {
            println("fuzz gate: ${gone.size} known differences are gone. If a fix removed them, run ./gradlew fuzzGate -Pupdate:")
            gone.forEach { println("  ${expected[it]}") }
        }
        if (added.isEmpty() && changed.isEmpty() && gone.isEmpty()) println("fuzz gate: ${lines.size} differences, as known")
        return added.isEmpty() && changed.isEmpty() && gone.isEmpty()
    }

    companion object {
        /** The seed of the cases of the gate. A target has its number of indexes in `Target.gateCount`. */
        const val SEED = 1L

        private const val HEADER = """# The known differences for the cases of `./gradlew fuzzGate` (seed $SEED).
# Each line is `<case name><tab><kind><tab><digest>`. The digest is a hash of all that the target compares.
# The gate fails for a difference that is not here (a regression), for a difference with another kind or digest, and
# for a line here that is no longer a difference. After a fix, add a regression case to
# modules/builtins/stdlib-impure/src/test/kotlin/rego4k/cases, then run `./gradlew fuzzGate -Pupdate` to write this file again.
# See verification/fuzz/README.md.
"""
    }
}

/** The line of each broken case of the round in the list of the known differences, by the name of the case. */
private fun Round<*>.lines(): Map<String, String> =
    broken.associate { it.case.name to "${it.case.name}\t${it.verdict.kind}\t${digest(it.verdict.outcomes)}" }

/** The first 12 hex digits of the SHA-256 of [text]. */
private fun digest(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }.take(12)

/** The command that examines the cases at the [index] of the [seed] again. */
fun command(target: String, seed: Long, index: Int) = "./gradlew fuzz -Ptargets=$target -Pseed=$seed -Pcase=$index"

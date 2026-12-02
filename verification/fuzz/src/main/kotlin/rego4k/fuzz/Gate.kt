package rego4k.fuzz

import rego4k.fuzz.comparison.BUILTIN_ERRORS
import rego4k.fuzz.comparison.Difference
import rego4k.fuzz.comparison.Outcome
import java.io.File
import java.security.MessageDigest

/**
 * The fuzz gate. It runs a fixed set of generated cases and compares the differences from OPA with [known], a list of
 * the differences that are known. Each line of the list is `<case name>\t<kind>\t<digest>`, for example:
 * ```
 * g1-417/reversed	OPA_ERROR	3f9a0c51d2e4
 * ```
 * The digest is a hash of both outcomes (see [digest]). Thus the gate also sees a known difference whose values or
 * error change. The gate fails for these changes:
 * - a new difference, because it is a regression,
 * - a known difference with a different kind or digest, because the change can be a regression,
 * - a known difference that is gone, so that the list stays correct. After a fix, run the gate with `--update` to
 *   write the list again.
 *
 * Returns true if the gate passes.
 */
internal fun gate(found: Map<String, Difference>, known: File, update: Boolean): Boolean {
    val lines = found.mapValues { (name, d) -> "$name\t${d.kind}\t${digest(d)}" }
    if (update) {
        known.writeText(HEADER + lines.values.sorted().joinToString("") { "$it\n" })
        println("fuzz gate: wrote ${lines.size} known differences to $known")
        return true
    }
    val expected = known.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.associateBy { it.substringBefore('\t') }
    val added = (lines.keys - expected.keys).sorted()
    val changed = lines.keys.filter { it in expected && lines[it] != expected[it] }.sorted()
    val gone = (expected.keys - lines.keys).sorted()
    if (added.isEmpty() && changed.isEmpty() && gone.isEmpty()) {
        println("fuzz gate: ${lines.size} differences, as known")
        return true
    }
    fun command(name: String) = "./gradlew fuzz -Pseed=$GATE_SEED -Pcase=${name.substringAfter('-').substringBefore('/')}"
    if (added.isNotEmpty()) {
        println("fuzz gate: ${added.size} new differences from OPA. This is a regression:")
        added.forEach { println("  ${lines[it]}   ($it: ${command(it)})") }
    }
    if (changed.isNotEmpty()) {
        println("fuzz gate: ${changed.size} known differences have a different outcome. Examine them:")
        changed.forEach { println("  ${expected[it]} -> ${lines[it]}   (${command(it)})") }
    }
    if (gone.isNotEmpty()) {
        println("fuzz gate: ${gone.size} known differences are gone. If a fix removed them, run ./gradlew fuzzGate -Pupdate:")
        gone.forEach { println("  ${expected[it]}") }
    }
    return false
}

/**
 * The first 12 hex digits of the SHA-256 of the outcomes of both engines. The digest holds only what the comparison
 * compares: the solutions, the error code, and the message of a builtin error. The message of another error can change
 * from run to run, for example the first of two unsafe vars in a message of OPA.
 */
private fun digest(d: Difference): String =
    MessageDigest.getInstance("SHA-256").digest("rego4k: ${compared(d.rego4k)}\nopa: ${compared(d.opa)}".toByteArray())
        .joinToString("") { "%02x".format(it) }.take(12)

private fun compared(o: Outcome) = if (o is Outcome.Failure && o.code !in BUILTIN_ERRORS) o.code else o.toString()

/** The seed of the generated programs of the gate. */
internal const val GATE_SEED = 1L

/** The number of generated programs of the gate. */
internal const val GATE_COUNT = 4500

private const val HEADER = """# The known differences between rego4k and OPA, for the cases of `./gradlew fuzzGate` (seed $GATE_SEED).
# Each line is `<case name><tab><kind><tab><digest>`. The digest is a hash of the outcomes of both engines.
# The gate fails for a difference that is not here (a regression), for a difference with another kind or digest, and
# for a line here that is no longer a difference. After a fix, add a regression case to
# packages/builtins/stdlib-impure/src/test/kotlin/rego4k/cases, then run `./gradlew fuzzGate -Pupdate` to write this file again.
# See verification/fuzz/README.md.
"""

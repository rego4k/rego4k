package rego4k.fuzz

import rego4k.fuzz.comparison.DifferenceKind
import java.io.File

/**
 * The fuzz gate. It runs a fixed set of generated cases and compares the differences from OPA with [known], a list of
 * the differences that are known. Each line of the list is `<case name>\t<kind>`, for example:
 * ```
 * g1-417/reversed	OPA_ERROR
 * ```
 * The gate fails for a new difference, because it is a regression. It also fails for a known difference that is now
 * gone, so that the list stays correct: after a fix, run the gate with `--update` to write the list again.
 * Returns true if the gate passes.
 */
internal fun gate(found: Map<String, DifferenceKind>, known: File, update: Boolean): Boolean {
    val lines = found.entries.map { (name, kind) -> "$name\t$kind" }.sorted()
    if (update) {
        known.writeText(HEADER + lines.joinToString("") { "$it\n" })
        println("fuzz gate: wrote ${lines.size} known differences to $known")
        return true
    }
    val expected = known.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.toSet()
    val added = lines.filter { it !in expected }
    val gone = expected.filter { it !in lines }
    if (added.isEmpty() && gone.isEmpty()) {
        println("fuzz gate: ${lines.size} differences, as known")
        return true
    }
    if (added.isNotEmpty()) {
        println("fuzz gate: ${added.size} new differences from OPA. This is a regression:")
        added.forEach { println("  $it   (./gradlew fuzz -Pseed=$GATE_SEED -Pcase=${it.substringAfter('-').substringBefore('/')})") }
    }
    if (gone.isNotEmpty()) {
        println("fuzz gate: ${gone.size} known differences are gone. If a fix removed them, run ./gradlew fuzzGate -Pupdate:")
        gone.forEach { println("  $it") }
    }
    return false
}

/** The seed of the generated cases of the gate. The gate task gives it to the fuzzer. */
private const val GATE_SEED = 1

private const val HEADER = """# The known differences between rego4k and OPA, for the cases of `./gradlew fuzzGate` (seed $GATE_SEED).
# Each line is `<case name><tab><kind>`. The gate fails for a difference that is not here (a regression), and for a
# line here that is no longer a difference. After a fix, add a regression case to packages/builtins/stdlib/src/test/kotlin/rego4k/cases,
# then run `./gradlew fuzzGate -Pupdate` to write this file again. See .tools/fuzz/README.md.
"""

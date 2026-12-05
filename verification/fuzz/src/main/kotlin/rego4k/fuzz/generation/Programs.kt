package rego4k.fuzz.generation

import rego4k.fuzz.generation.builtins.Arguments
import rego4k.fuzz.generation.builtins.BuiltinSignature
import rego4k.fuzz.generation.builtins.capabilities
import java.io.File
import kotlin.random.Random

/** The generated programs of each seed. They call the [builtins] of OPA, with good [arguments] for some of them. */
class Programs(val builtins: List<BuiltinSignature>, private val arguments: Arguments) {
    /** The program at the [index] of the [seed]. The same [seed] and [index] always give the same program. */
    fun program(seed: Long, index: Int): Program =
        Generator(Random(seed * 1_000_003 + index), builtins, arguments, Random(seed * 1_000_033 + index)).program()

    companion object {
        /** The programs with the builtins of the binary [opa]. If [slow] is true, they also have the patterns that take exponential time in a backtracking regex engine. */
        fun of(opa: File, slow: Boolean) = Programs(capabilities(opa), Arguments.read(slow))
    }
}

package rego4k.fuzz.generation.builtins

/**
 * Good arguments for some builtins, for example the patterns of `regex.match` or a JWT for `io.jwt.decode`.
 * A random term of the right type is rarely a valid pattern or token, so without these arguments most calls only give errors.
 *
 * The arguments are in the resource `arguments.txt`. Each line is `<builtin> <index of the argument> <Rego term>`.
 * If the index ends with `!`, the argument is [required]: only the terms of the list are safe for it, because a
 * random value can make a result that uses all the memory, for example `numbers.range(0, 1e400)`.
 */
class Arguments private constructor(private val terms: Map<Pair<String, Int>, List<String>>, private val required: Set<Pair<String, Int>>) {
    /** The terms for the argument [index] of the builtin [name], or an empty list. */
    operator fun get(name: String, index: Int): List<String> = terms[name to index] ?: emptyList()

    /** True if the argument [index] of the builtin [name] must be one of its terms. */
    fun required(name: String, index: Int) = name to index in required

    companion object {
        /**
         * Reads `arguments.txt`. If [slow] is true, it also reads `slow-arguments.txt`: patterns that take exponential time
         * in a backtracking regex engine.
         */
        fun read(slow: Boolean): Arguments {
            val lines = listOfNotNull("arguments.txt", "slow-arguments.txt".takeIf { slow })
                .flatMap { Arguments::class.java.getResource(it)!!.readText().lines() }
                .filter { it.isNotBlank() && !it.startsWith("#") }
                .map { line -> line.split(' ', limit = 3).let { (name, index, term) -> Triple(name, index, term) } }
            return Arguments(
                lines.groupBy({ (name, index, _) -> name to index.removeSuffix("!").toInt() }, { it.third }),
                lines.filter { it.second.endsWith("!") }.map { (name, index, _) -> name to index.removeSuffix("!").toInt() }.toSet(),
            )
        }
    }
}

package rego4k.benchmark.thresholds

import java.io.File

/**
 * The maximum ratio of the time of rego4k to the time of native OPA, for a group of the categories of the suite.
 * A category is the directory of a conformance case, for example `strings` or `jwtdecodeverify`.
 * A category is in the group if its name starts with one of the [prefixes].
 * A group with no prefixes holds all the categories.
 */
class Threshold(val group: String, val maxRatio: Double, val prefixes: List<String>) {
    fun holds(category: String) = prefixes.isEmpty() || prefixes.any { category.startsWith(it) }

    companion object {
        /**
         * Reads the thresholds from [file]. A line has the name of a group, its maximum ratio and its prefixes.
         * A line that starts with a space adds prefixes to the group of the line above it.
         * The reader ignores empty lines and the lines that start with `#`.
         */
        fun read(file: File): List<Threshold> {
            val thresholds = mutableListOf<Threshold>()
            for (line in file.readLines().filter { it.isNotBlank() && !it.startsWith("#") }) {
                val words = line.trim().split(Regex("\\s+"))
                thresholds += if (line.first().isWhitespace()) {
                    val group = thresholds.removeLast()
                    Threshold(group.group, group.maxRatio, group.prefixes + words)
                } else {
                    Threshold(words[0], words[1].toDouble(), words.drop(2))
                }
            }
            return thresholds
        }
    }
}

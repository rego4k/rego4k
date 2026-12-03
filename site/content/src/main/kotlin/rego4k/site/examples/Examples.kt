package rego4k.site.examples

import java.io.File

/**
 * An example of code that a page shows: the lines of a test source [file] between `// example <name>` and
 * `// example end` (`#` in place of `//` in Rego). The test that holds the lines compiles and runs them, so the site
 * shows only code that works.
 */
class Example(val name: String, val file: File, val code: String)

/** The examples in the test sources, by their names. */
class Examples(private val byName: Map<String, Example>) {
    val names: Set<String> get() = byName.keys

    operator fun get(name: String): Example =
        byName[name] ?: throw IllegalArgumentException("No test source has the example \"$name\". Mark its lines with `// example $name` and `// example end`.")

    companion object {
        private val marker = Regex("""^\s*(?://|#) example (\S+)\s*$""")

        /** The examples in the files below [dir]. */
        fun read(dir: File): Examples {
            val examples = dir.walkTopDown().filter { it.isFile }.sortedBy { it.path }.flatMap { examplesIn(it) }.toList()
            examples.groupBy { it.name }.filterValues { it.size > 1 }.keys.firstOrNull()?.let { throw IllegalArgumentException("Two examples have the name \"$it\".") }
            return Examples(examples.associateBy { it.name })
        }

        private fun examplesIn(file: File): List<Example> {
            val examples = mutableListOf<Example>()
            var open: Pair<String, MutableList<String>>? = null
            file.readLines().forEachIndexed { i, line ->
                val name = marker.find(line)?.groupValues?.get(1)
                when {
                    name == null -> open?.second?.add(line)
                    name != "end" && open != null -> throw IllegalArgumentException("$file:${i + 1}: the example \"${open.first}\" has no end before \"$name\".")
                    name != "end" -> open = name to mutableListOf()
                    open == null -> throw IllegalArgumentException("$file:${i + 1}: an example ends, but none started.")
                    else -> {
                        examples += Example(open.first, file, open.second.joinToString("\n").trimIndent())
                        open = null
                    }
                }
            }
            if (open != null) throw IllegalArgumentException("$file: the example \"${open.first}\" has no end.")
            return examples
        }
    }
}

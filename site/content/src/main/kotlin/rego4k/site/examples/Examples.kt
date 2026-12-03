package rego4k.site.examples

import java.io.File

/**
 * An example of code that a page shows: the [lines] of a source [file] between `// example <name>` and `// example end`
 * (`#` in place of `//` in Rego). The file is a test, or a program of `site/examples` that a test runs. Thus the site
 * shows only code that compiles and works. [path] is the path of the file from the root of the repository.
 */
class Example(val name: String, val file: File, val path: String, val lines: IntRange, val code: String) {
    /** The lines of the example in the file on GitHub, for example `.../Authorization.kt#L20-L22`. */
    val url: String get() = "$GITHUB_FILES$path#L${lines.first}-L${lines.last}"

    companion object {
        /** The URL of the files of the repository on GitHub. A path from the root of the repository follows it. */
        const val GITHUB_FILES = "https://github.com/rego4k/rego4k/blob/main/"
    }
}

/** The examples in the sources, by their names. */
class Examples(private val byName: Map<String, Example>) {
    val names: Set<String> get() = byName.keys

    operator fun get(name: String): Example =
        byName[name] ?: throw IllegalArgumentException("No source has the example \"$name\". Mark its lines with `// example $name` and `// example end`.")

    companion object {
        private val marker = Regex("""^\s*(?://|#) example (\S+)\s*$""")

        /** The examples in the files below [dirs], which are directories of the [repository]. */
        fun read(repository: File, vararg dirs: File): Examples {
            val examples = dirs.asSequence().flatMap { it.walkTopDown() }.filter { it.isFile }.sortedBy { it.path }
                .flatMap { examplesIn(it, it.canonicalFile.relativeTo(repository.canonicalFile).invariantSeparatorsPath) }.toList()
            examples.groupBy { it.name }.filterValues { it.size > 1 }.keys.firstOrNull()?.let { throw IllegalArgumentException("Two examples have the name \"$it\".") }
            return Examples(examples.associateBy { it.name })
        }

        /** The examples in the [file] at the [path] of the repository. */
        private fun examplesIn(file: File, path: String): List<Example> {
            val examples = mutableListOf<Example>()
            var open: Pair<String, MutableList<String>>? = null
            var first = 0
            file.readLines().forEachIndexed { i, line ->
                val name = marker.find(line)?.groupValues?.get(1)
                when {
                    name == null -> open?.second?.add(line)
                    name != "end" && open != null -> throw IllegalArgumentException("$file:${i + 1}: the example \"${open.first}\" has no end before \"$name\".")
                    name != "end" -> {
                        open = name to mutableListOf()
                        first = i + 2
                    }
                    open == null -> throw IllegalArgumentException("$file:${i + 1}: an example ends, but none started.")
                    else -> {
                        examples += Example(open.first, file, path, first..i, open.second.joinToString("\n").trimIndent())
                        open = null
                    }
                }
            }
            if (open != null) throw IllegalArgumentException("$file: the example \"${open.first}\" has no end.")
            return examples
        }
    }
}

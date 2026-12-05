package rego4k.gradle.checks

import org.gradle.api.GradleException
import org.gradle.api.tasks.CacheableTask

/**
 * Fails if a Kotlin file has an import that it does not use. An unused import is not in the bytecode, so the unused-code
 * check cannot see it. It can hide a dependency that the package rules forbid, because ArchUnit also reads bytecode.
 *
 * This check reads the source: an import is used if its name occurs in the file outside the import and package lines.
 * A star import always counts as used. Kotlin calls some functions without their name (see [OPERATOR_NAMES]). An import
 * of one of these names also counts as used. A declaration with the same name, for example `operator fun invoke` in the
 * file, is not a use of the import. A name before a dot is a receiver type and a use, also with type arguments, for example
 * `Json` in `fun <NODE> Json<NODE>.source()`.
 */
@CacheableTask
abstract class UnusedImports : KotlinSourceCheck() {
    init {
        description = "Fails if a Kotlin file has an import that it does not use"
    }

    override fun verify() {
        val src = sourceDirectory.get().asFile
        val importLine = Regex("""^import\s+([\w.`]+)\s*$""")
        val unused = kotlinFiles.files.sorted().flatMap { file ->
            val lines = file.readLines()
            val code = lines.filterNot { it.startsWith("import ") || it.startsWith("package ") }.joinToString("\n")
            lines.mapNotNull { importLine.matchEntire(it)?.groupValues?.get(1) }
                .filter { name -> !name.endsWith(".*") }
                .map { it.substringAfterLast('.').trim('`') }
                .filter { name ->
                    val declaration = Regex("""\b(fun|val|var|class|object)\s+(<[^>]*>\s*)?([\w.<>?, ]+\.)?${Regex.escape(name)}\b(?!\s*(<[^>]*>)?\s*\.)""")
                    name !in OPERATOR_NAMES && !Regex("""(?<![\w$])${Regex.escape(name)}\b""").containsMatchIn(code.replace(declaration, ""))
                }
                .map { "src/${file.relativeTo(src).invariantSeparatorsPath}: import of $it" }
        }
        if (unused.isNotEmpty()) throw GradleException(unused.joinToString("\n") + "\n\nRemove each import that the file does not use.")
    }

    private companion object {
        /**
         * The functions that Kotlin calls without their name: `getValue`, `setValue` and `provideDelegate` for `by`,
         * `componentN` for a destructuring declaration, and `plus`, `minus`, `times`, `div` and `rem` for the operators
         * `+`, `-`, `*`, `/` and `%`.
         */
        val OPERATOR_NAMES = setOf("getValue", "setValue", "provideDelegate", "plus", "minus", "times", "div", "rem") + (1..9).map { "component$it" }
    }
}

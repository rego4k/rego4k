package rego4k.gradle.checks

import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity

/**
 * Fails if a package has more than [MAX_FILES] Kotlin files, unless the [allowList] (`large-packages.txt`) allows it.
 * A package with many files hides its concepts. The check counts the files of each source set separately.
 */
@CacheableTask
abstract class PackageSize : KotlinSourceCheck() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val allowList: RegularFileProperty

    init {
        description = "Fails if a package has more than $MAX_FILES Kotlin files, unless large-packages.txt allows it"
    }

    override fun verify() {
        val allowed = allowList.get().asFile.readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.associate { line ->
            val reason = line.substringAfter(':', "").trim()
            if (reason.isEmpty()) throw GradleException("large-packages.txt: give the reason after a colon: $line")
            line.substringBefore(':').trim() to reason
        }
        val tooLarge = packages().flatMap { (set, packages) ->
            packages.filter { (pkg, files) -> files.size > MAX_FILES && pkg !in allowed }
                .map { (pkg, files) -> "Package $pkg (src/$set) has ${files.size} Kotlin files. The maximum is $MAX_FILES." }
        }
        if (tooLarge.isNotEmpty()) throw GradleException(
            tooLarge.joinToString("\n") + """

            Divide the package into packages for its concepts. See "A structure that shows the domain" in AGENTS.md.

            Only if each file is an example of the same kind of thing, add the package to large-packages.txt in the root,
            with the reason after a colon. For example, each file of rego4k.values is one kind of Value:
                rego4k.values: one file for each kind of Value.
            Do not add a package that holds different concepts. Divide it.
            """.trimIndent(),
        )
    }

    private companion object {
        const val MAX_FILES = 7
    }
}

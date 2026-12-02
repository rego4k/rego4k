package rego4k.gradle.checks

import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal

/**
 * Fails if the directory of the module, or a directory between it and the root, has no `README.md`. A reader must find
 * the bounded context of a module before they read its code.
 */
@CacheableTask
abstract class Readmes : Check() {
    /** The root directory of the build. */
    @get:Internal
    abstract val rootDirectory: DirectoryProperty

    /** The paths below [rootDirectory] of the directories that must have a `README.md`. */
    @get:Internal
    abstract val directories: ListProperty<String>

    /** The directories of [directories] that have no `README.md`. This list is the input of the check. The text of a README is not. */
    @get:Input
    val missing: List<String>
        get() = directories.get().filter { !rootDirectory.get().file("$it/README.md").asFile.isFile }

    init {
        description = "Fails if the directory of the module, or a directory above it, has no README.md"
    }

    override fun verify() {
        if (missing.isNotEmpty()) throw GradleException(
            missing.joinToString("\n") { "$it has no README.md." } + """

            Add a README.md that explains the bounded context of the directory: the problem that it solves, the concepts
            that it holds, and why it is separate from the directories next to it.
            """.trimIndent(),
        )
    }
}

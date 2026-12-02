package rego4k.gradle.checks

import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileTree
import org.gradle.api.tasks.IgnoreEmptyDirectories
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import java.io.File

/** A check that reads the Kotlin files of each source set of a module, for example `src/main/kotlin/rego4k/values/Num.kt`. */
abstract class KotlinSourceCheck : Check() {
    /** The `src` directory of the module. */
    @get:Internal
    abstract val sourceDirectory: DirectoryProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    @get:IgnoreEmptyDirectories
    val kotlinFiles: FileTree
        get() = sourceDirectory.asFileTree.matching { include("*/kotlin/**/*.kt") }

    init {
        sourceDirectory.convention(project.layout.projectDirectory.dir("src"))
    }

    /**
     * The Kotlin files of each package, by source set and then by package. The name of a package comes from its
     * directory, for example `rego4k.values` for `src/main/kotlin/rego4k/values`.
     */
    protected fun packages(): Map<String, Map<String, List<File>>> {
        val src = sourceDirectory.get().asFile
        return kotlinFiles.files.sorted().groupBy { it.relativeTo(src).invariantSeparatorsPath.substringBefore('/') }
            .mapValues { (set, files) ->
                val root = src.resolve("$set/kotlin")
                files.groupBy { it.parentFile.relativeTo(root).invariantSeparatorsPath.replace('/', '.') }
            }
    }
}

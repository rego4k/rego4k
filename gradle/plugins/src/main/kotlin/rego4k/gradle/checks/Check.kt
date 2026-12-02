package rego4k.gradle.checks

import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction

/**
 * A check of a module that `./gradlew check` runs. If the check passes, the task writes the empty file [passed]. A task
 * that has no output always runs. With this output, Gradle skips the check if its inputs did not change, or takes the
 * result from the build cache. Each subclass must have the annotation `@CacheableTask`, because a subclass does not inherit it.
 */
abstract class Check : DefaultTask() {
    @get:OutputFile
    abstract val passed: RegularFileProperty

    init {
        group = "verification"
        passed.convention(project.layout.buildDirectory.file("checks/$name"))
    }

    /** Throws a `GradleException` that tells each problem, if the module does not pass the check. */
    protected abstract fun verify()

    @TaskAction
    fun run() {
        verify()
        passed.get().asFile.writeText("")
    }
}

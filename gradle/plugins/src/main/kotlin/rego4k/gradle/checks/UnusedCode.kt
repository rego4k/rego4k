package rego4k.gradle.checks

import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.process.CommandLineArgumentProvider

/**
 * Fails if a declaration in the [checkedClasses] has no use in the [allClasses] of the build: in main code, tests or the
 * benchmark. The compiler does not report unused declarations that are not local. The tool `verification/unused-code`
 * does. If the check passes, the task writes the empty file [passed], as a [Check] does.
 */
@CacheableTask
abstract class UnusedCode : JavaExec() {
    /** The classes of the main source set of this module. */
    @get:Classpath
    abstract val checkedClasses: ConfigurableFileCollection

    /** The classes of each source set of each module. */
    @get:Classpath
    abstract val allClasses: ConfigurableFileCollection

    /** The runtime classpath of each source set of each module. The tool loads the classes that [allClasses] use from it. */
    @get:Classpath
    abstract val allClasspaths: ConfigurableFileCollection

    @get:OutputFile
    abstract val passed: RegularFileProperty

    init {
        group = "verification"
        description = "Fails if a declaration in the main code of this module has no use in the build"
        mainClass.set("rego4k.unused.UnusedCodeKt")
        passed.convention(project.layout.buildDirectory.file("checks/$name"))
        argumentProviders.add(CommandLineArgumentProvider { listOf(checkedClasses.asPath, allClasses.asPath, allClasspaths.asPath) })
    }

    @TaskAction
    override fun exec() {
        super.exec()
        passed.get().asFile.writeText("")
    }
}

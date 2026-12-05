package rego4k.gradle.interop

import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.process.CommandLineArgumentProvider

/**
 * Fails if public, non-volatile Kotlin declarations in [checkedClasses] break Java interoperability:
 * `@JvmInline value class`, synthetic-only constructors, hyphen-mangled methods, `Companion.invoke` without
 * `@JvmStatic`, or functions/constructors with trailing default arguments missing `@JvmOverloads`.
 */
@CacheableTask
abstract class JavaInterop : JavaExec() {
    /** The compiled classes of the main source set of this module. */
    @get:Classpath
    abstract val checkedClasses: ConfigurableFileCollection

    @get:OutputFile
    abstract val passed: RegularFileProperty

    init {
        group = "verification"
        description = "Fails if public APIs in this module miss required Java interop conveniences"
        mainClass.set("rego4k.unused.JavaInteropKt")
        passed.convention(project.layout.buildDirectory.file("checks/$name"))
        argumentProviders.add(CommandLineArgumentProvider { listOf(checkedClasses.asPath) })
    }

    @TaskAction
    override fun exec() {
        super.exec()
        passed.get().asFile.writeText("")
    }
}

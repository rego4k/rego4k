package rego4k.gradle.decisions

import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction

/** Writes the [version] of rego4k into the Kotlin source file `rego4k/decisions/signing/Rego4kVersion.kt` in the [directory]. */
@CacheableTask
abstract class WriteVersion : DefaultTask() {
    @get:Input
    abstract val version: Property<String>

    @get:OutputDirectory
    abstract val directory: DirectoryProperty

    @TaskAction
    fun write() {
        val file = directory.get().file("rego4k/decisions/signing/Rego4kVersion.kt").asFile
        file.parentFile.mkdirs()
        file.writeText("package rego4k.decisions.signing\n\n/** The version of rego4k. The build writes it. */\ninternal val REGO4K_VERSION = \"${version.get()}\"\n")
    }
}

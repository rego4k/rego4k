package rego4k.gradle.fuzz

import org.gradle.api.file.RegularFile
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.process.CommandLineArgumentProvider

/**
 * The flags of the fuzz gate: `--gate=<file>`, with the [file] of the known differences. If [update] is true, also
 * `--update`: then the fuzzer writes the file again.
 */
class KnownDifferences(
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    val file: RegularFile,
    @get:Input
    val update: Boolean,
) : CommandLineArgumentProvider {
    override fun asArguments() = listOf("--gate=${file.asFile.absolutePath}") + if (update) listOf("--update") else emptyList()
}

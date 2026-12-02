package rego4k.gradle.fuzz

import org.gradle.api.file.Directory
import org.gradle.api.file.RegularFile
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.process.CommandLineArgumentProvider

/**
 * The arguments of the fuzzer (`rego4k.fuzz.FuzzKt`): the [opa] binary, the [opaTests] (the conformance suite), the
 * [output] directory, and then the [flags]. The files are inputs, but their absolute paths are not. Thus a result of the
 * fuzz gate in the build cache is valid in each copy of the repository.
 */
class FuzzArguments(
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    val opa: Provider<RegularFile>,
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    val opaTests: Provider<Directory>,
    @get:Internal
    val output: Provider<Directory>,
    @get:Input
    val flags: List<String>,
) : CommandLineArgumentProvider {
    override fun asArguments() = listOf(opa, opaTests, output).map { it.get().asFile.absolutePath } + flags
}

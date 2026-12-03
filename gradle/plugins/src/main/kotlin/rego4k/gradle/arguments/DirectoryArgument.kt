package rego4k.gradle.arguments

import org.gradle.api.file.Directory
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.process.CommandLineArgumentProvider

/**
 * The JVM argument that gives a test or an application the [directory] in the system [property]: `-D<property>=<path>`.
 * The files of the directory are an input of the task, but its absolute path is not. Thus a test result in the build
 * cache is valid in each copy of the repository. For example, the tests that read the OPA conformance suite get its
 * directory in `opa.tests.dir`.
 */
class DirectoryArgument(
    @get:Input
    val property: String,
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    val directory: Provider<Directory>,
) : CommandLineArgumentProvider {
    override fun asArguments() = listOf("-D$property=${directory.get().asFile.absolutePath}")
}

package rego4k.gradle.conformance

import org.gradle.api.file.Directory
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.process.CommandLineArgumentProvider

/**
 * The JVM argument that gives the tests the [directory] of the OPA conformance suite: `-Dopa.tests.dir=<path>`. The
 * cases are an input of the tests, but their absolute path is not. Thus a test result in the build cache is valid in
 * each copy of the repository.
 */
class OpaTestsDirectory(
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    val directory: Provider<Directory>,
) : CommandLineArgumentProvider {
    override fun asArguments() = listOf("-Dopa.tests.dir=${directory.get().asFile.absolutePath}")
}

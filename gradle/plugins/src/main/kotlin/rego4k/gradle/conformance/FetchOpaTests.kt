package rego4k.gradle.conformance

import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import java.io.File
import java.net.URI

/**
 * Downloads the YAML test cases of the OPA conformance suite of the [release] into the [directory]. The build cache
 * keeps the cases. Thus a module or a copy of the repository does not download them again.
 */
@CacheableTask
abstract class FetchOpaTests : DefaultTask() {
    /** The tag of the OPA release, for example `v1.23.0`. */
    @get:Input
    abstract val release: Property<String>

    @get:OutputDirectory
    abstract val directory: DirectoryProperty

    @TaskAction
    fun fetch() {
        val version = release.get()
        val dir = directory.get().asFile
        val tarball = File(temporaryDir, "opa.tar.gz")
        URI("https://codeload.github.com/open-policy-agent/opa/tar.gz/refs/tags/$version")
            .toURL().openStream().use { input -> tarball.outputStream().use { input.copyTo(it) } }
        dir.deleteRecursively(); dir.mkdirs()
        val proc = ProcessBuilder(
            "tar", "-xzf", tarball.absolutePath, "-C", dir.absolutePath,
            "--strip-components=6", "opa-${version.removePrefix("v")}/v1/test/cases/testdata/v1"
        ).inheritIO().start()
        check(proc.waitFor() == 0) { "failed to extract OPA test cases" }
    }
}
